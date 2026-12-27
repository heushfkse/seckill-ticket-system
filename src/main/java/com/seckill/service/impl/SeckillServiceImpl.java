package com.seckill.service.impl;

import com.seckill.common.BizException;
import com.seckill.common.IdGenerator;
import com.seckill.common.RedisKeys;
import com.seckill.common.ResultCode;
import com.seckill.common.SeckillStatus;
import com.seckill.domain.entity.Activity;
import com.seckill.domain.entity.SeckillRequest;
import com.seckill.dto.SeckillCommand;
import com.seckill.dto.SeckillResultVO;
import com.seckill.mapper.SeckillRequestMapper;
import com.seckill.metrics.SeckillMetrics;
import com.seckill.mq.OrderMessage;
import com.seckill.mq.OrderMessagePublisher;
import com.seckill.service.ActivityService;
import com.seckill.service.CompensationService;
import com.seckill.service.SeckillService;
import com.seckill.config.LuaScripts;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class SeckillServiceImpl implements SeckillService {

    private static final String FIELD_STATUS = "status";
    private static final String FIELD_ORDER_NO = "orderNo";
    private static final String FIELD_MESSAGE = "message";

    private final StringRedisTemplate redisTemplate;
    private final LuaScripts scripts;
    private final ActivityService activityService;
    private final SeckillRequestMapper requestMapper;
    private final OrderMessagePublisher publisher;
    private final CompensationService compensationService;
    private final SeckillMetrics metrics;

    @Value("${seckill.idem-ttl-minutes:10}")
    private long idemTtlMinutes;

    @Value("${seckill.request-cache-seconds:3600}")
    private long requestCacheSeconds;

    @Override
    public SeckillResultVO seckill(SeckillCommand command, String idempotencyKey) {
        long start = System.nanoTime();
        String resultTag = "FAILED";
        String requestId = null;
        try {
            long activityId = command.getActivityId();
            long userId = command.getUserId();
            int quantity = command.getQuantity() == null ? 1 : command.getQuantity();

            Activity activity = activityService.getCachedActivity(activityId);
            if (!activity.inWindow(LocalDateTime.now())) {
                throw new BizException(ResultCode.EXPIRED, "当前不在抢购时间窗口内");
            }

            requestId = IdGenerator.requestId();

            // 幂等防线①：Idempotency-Key 维度（可选）
            if (idempotencyKey != null && !idempotencyKey.isBlank()) {
                String keyIdem = RedisKeys.idemKey(idempotencyKey);
                if (!tryLock(keyIdem, requestId)) {
                    resultTag = "DUPLICATE";
                    return duplicate(redisTemplate.opsForValue().get(keyIdem), userId, activityId);
                }
            }
            // 幂等防线①：用户＋场次维度，多线程并发也只可能有一个 requestId 抢到
            String userKey = RedisKeys.idem(userId, activityId);
            if (!tryLock(userKey, requestId)) {
                resultTag = "DUPLICATE";
                return duplicate(redisTemplate.opsForValue().get(userKey), userId, activityId);
            }

            // 库存 key 已由场次缓存回源时预热（见 ActivityServiceImpl#getCachedActivity）
            Long remain = redisTemplate.execute(scripts.reserve,
                    List.of(RedisKeys.stock(activityId), RedisKeys.users(activityId)),
                    String.valueOf(userId), String.valueOf(quantity));

            if (remain == null) {
                throw new BizException(ResultCode.SYSTEM_ERROR, "库存预扣失败");
            }
            if (remain == -2L) {
                resultTag = "DUPLICATE";
                return duplicate(null, userId, activityId);
            }
            if (remain == -1L) {
                // 售罄时释放用户维度占位，否则用户在 10 分钟内无法重试（超时关单回补库存后应允许再抢）
                redisTemplate.delete(userKey);
                // 售罄是同步可判定的结果，直接返回，不落库也不写结果缓存（避免无效流量产生任何额外写放大）
                resultTag = "SOLD_OUT";
                log.debug("售罄 activityId={} userId={} requestId={}", activityId, userId, requestId);
                return new SeckillResultVO(requestId, SeckillStatus.SOLD_OUT.name(), null, "库存不足", false);
            }

            // 幂等防线②：请求流水主键
            saveRequest(requestId, userId, activityId, quantity, SeckillStatus.PROCESSING, null, null);
            cacheRequest(requestId, SeckillStatus.PROCESSING, null, null);

            try {
                publisher.send(new OrderMessage(requestId, userId, activityId, quantity, MDC.get("traceId")));
            } catch (Exception e) {
                log.error("下单消息入队失败，执行补偿 requestId={}", requestId, e);
                requestMapper.updateStatus(requestId, SeckillStatus.FAILED.name(), null, "消息入队失败");
                cacheRequest(requestId, SeckillStatus.FAILED, null, "消息入队失败");
                compensationService.rollback(requestId, activityId, userId, quantity, "MQ_SEND_FAIL");
                redisTemplate.delete(userKey);
                throw new BizException(ResultCode.SYSTEM_ERROR, "下单失败，请稍后重试");
            }

            resultTag = "ACCEPTED";
            log.info("预扣成功，转异步下单 requestId={} userId={} activityId={} remain={}",
                    requestId, userId, activityId, remain);
            return new SeckillResultVO(requestId, SeckillStatus.PROCESSING.name(), null, null, false);
        } finally {
            metrics.recordRequest(resultTag, System.nanoTime() - start);
        }
    }

    @Override
    public SeckillResultVO result(String requestId) {
        SeckillRequest request = requestMapper.selectById(requestId);
        if (request == null) {
            Map<Object, Object> cached = redisTemplate.opsForHash().entries(RedisKeys.request(requestId));
            if (cached.isEmpty()) {
                throw new BizException(ResultCode.NOT_FOUND, "请求不存在: " + requestId);
            }
            return new SeckillResultVO(requestId, str(cached.get(FIELD_STATUS)),
                    str(cached.get(FIELD_ORDER_NO)), str(cached.get(FIELD_MESSAGE)), false);
        }
        return new SeckillResultVO(requestId, request.getStatus(), request.getOrderNo(), request.getMessage(), false);
    }

    private boolean tryLock(String key, String requestId) {
        return Boolean.TRUE.equals(redisTemplate.opsForValue()
                .setIfAbsent(key, requestId, Duration.ofMinutes(idemTtlMinutes)));
    }

    private SeckillResultVO duplicate(String requestId, long userId, long activityId) {
        if (requestId == null) {
            SeckillRequest latest = requestMapper.selectLatestByUser(userId, activityId);
            if (latest == null) {
                // 抢到 Lua 占位的那次请求仍在落库/投递中，并发重试应返回「处理中」而不是报错
                return new SeckillResultVO(null, SeckillStatus.PROCESSING.name(), null, null, true);
            }
            return new SeckillResultVO(latest.getRequestId(), latest.getStatus(),
                    latest.getOrderNo(), latest.getMessage(), true);
        }
        Map<Object, Object> cached = redisTemplate.opsForHash().entries(RedisKeys.request(requestId));
        if (!cached.isEmpty()) {
            return new SeckillResultVO(requestId, str(cached.get(FIELD_STATUS)),
                    str(cached.get(FIELD_ORDER_NO)), str(cached.get(FIELD_MESSAGE)), true);
        }
        SeckillRequest request = requestMapper.selectById(requestId);
        if (request == null) {
            return new SeckillResultVO(requestId, SeckillStatus.PROCESSING.name(), null, null, true);
        }
        return new SeckillResultVO(requestId, request.getStatus(), request.getOrderNo(),
                request.getMessage(), true);
    }

    private void saveRequest(String requestId, long userId, long activityId, int quantity,
                             SeckillStatus status, String orderNo, String message) {
        SeckillRequest request = new SeckillRequest();
        request.setRequestId(requestId);
        request.setUserId(userId);
        request.setActivityId(activityId);
        request.setStatus(status.name());
        request.setOrderNo(orderNo);
        request.setMessage(message);
        request.setQuantity(quantity);
        try {
            requestMapper.insert(request);
        } catch (DuplicateKeyException e) {
            log.info("请求流水已存在，忽略重复写入 requestId={}", requestId);
        }
    }

    private void cacheRequest(String requestId, SeckillStatus status, String orderNo, String message) {
        String key = RedisKeys.request(requestId);
        Map<String, String> body = new java.util.HashMap<>();
        body.put(FIELD_STATUS, status.name());
        if (orderNo != null) {
            body.put(FIELD_ORDER_NO, orderNo);
        }
        if (message != null) {
            body.put(FIELD_MESSAGE, message);
        }
        redisTemplate.opsForHash().putAll(key, body);
        redisTemplate.expire(key, Duration.ofSeconds(requestCacheSeconds));
    }

    private String str(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
