package com.seckill.service.impl;

import com.seckill.common.IdGenerator;
import com.seckill.common.OrderState;
import com.seckill.common.RedisKeys;
import com.seckill.common.SeckillStatus;
import com.seckill.domain.entity.Activity;
import com.seckill.domain.entity.SeckillOrder;
import com.seckill.domain.entity.SeckillRequest;
import com.seckill.mapper.ActivityMapper;
import com.seckill.mapper.SeckillOrderMapper;
import com.seckill.mapper.SeckillRequestMapper;
import com.seckill.metrics.SeckillMetrics;
import com.seckill.mq.OrderMessage;
import com.seckill.mq.OrderProcessResult;
import com.seckill.service.CompensationService;
import com.seckill.service.OrderProcessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderProcessorImpl implements OrderProcessor {

    private final SeckillOrderMapper orderMapper;
    private final SeckillRequestMapper requestMapper;
    private final ActivityMapper activityMapper;
    private final StringRedisTemplate redisTemplate;
    private final CompensationService compensationService;
    private final SeckillMetrics metrics;
    private final TransactionTemplate transactionTemplate;

    @Value("${seckill.order.expire-minutes:15}")
    private long expireMinutes;

    @Value("${seckill.request-cache-seconds:3600}")
    private long requestCacheSeconds;

    @Override
    public OrderProcessResult process(OrderMessage message) {
        SeckillRequest request = requestMapper.selectById(message.requestId());
        if (request == null) {
            log.warn("请求流水不存在，丢弃消息 requestId={}", message.requestId());
            return OrderProcessResult.SKIP;
        }
        if (!SeckillStatus.PROCESSING.name().equals(request.getStatus())) {
            log.info("请求已终态，幂等跳过 requestId={} status={}", message.requestId(), request.getStatus());
            return OrderProcessResult.SKIP;
        }
        try {
            String orderNo = transactionTemplate.execute(status -> createOrder(message));
            if (orderNo == null) {
                compensateAndMark(message, "DB 库存不足", SeckillStatus.SOLD_OUT);
                return OrderProcessResult.SOLD_OUT;
            }
            metrics.orderCreated();
            cacheRequest(message.requestId(), SeckillStatus.SUCCESS, orderNo, null);
            log.info("下单成功 requestId={} orderNo={} userId={} activityId={}",
                    message.requestId(), orderNo, message.userId(), message.activityId());
            return OrderProcessResult.SUCCESS;
        } catch (DuplicateKeyException e) {
            return handleDuplicateKey(message, e);
        } catch (Exception e) {
            log.error("下单处理异常，等待重试 requestId={}", message.requestId(), e);
            return OrderProcessResult.RETRY;
        }
    }

    @Override
    public void fail(OrderMessage message, String reason) {
        compensateAndMark(message, reason, SeckillStatus.FAILED);
    }

    /**
     * 事务内：DB 库存 CAS 扣减 + 插订单 + 更新请求状态；唯一键冲突会回滚整段扣减。
     *
     * @return 订单号；null 表示 DB 库存不足
     */
    private String createOrder(OrderMessage message) {
        int deducted = activityMapper.deductStock(message.activityId(), message.quantity());
        if (deducted == 0) {
            requestMapper.updateStatus(message.requestId(), SeckillStatus.SOLD_OUT.name(), null, "DB 库存不足");
            return null;
        }
        Activity activity = activityMapper.selectById(message.activityId());
        SeckillOrder order = new SeckillOrder();
        order.setOrderNo(IdGenerator.orderNo());
        order.setRequestId(message.requestId());
        order.setUserId(message.userId());
        order.setActivityId(message.activityId());
        order.setAmount(activity.getPrice().multiply(BigDecimal.valueOf(message.quantity())));
        order.setState(OrderState.CREATED.name());
        order.setStateVersion(0);
        order.setExpireAt(LocalDateTime.now().plusMinutes(expireMinutes));
        orderMapper.insert(order);

        requestMapper.updateStatus(message.requestId(), SeckillStatus.SUCCESS.name(), order.getOrderNo(), null);
        return order.getOrderNo();
    }

    private OrderProcessResult handleDuplicateKey(OrderMessage message, DuplicateKeyException e) {
        SeckillOrder existing = orderMapper.selectByRequestId(message.requestId());
        if (existing != null) {
            // 消息重复消费：订单其实已创建成功，补写请求状态即可，不能重复补偿
            requestMapper.updateStatus(message.requestId(), SeckillStatus.SUCCESS.name(),
                    existing.getOrderNo(), "重复消息幂等处理");
            cacheRequest(message.requestId(), SeckillStatus.SUCCESS, existing.getOrderNo(), null);
            log.info("重复消息，复用已存在订单 requestId={} orderNo={}", message.requestId(), existing.getOrderNo());
            return OrderProcessResult.SUCCESS;
        }
        log.warn("user+activity 唯一键冲突，用户已有票 requestId={} userId={} activityId={}",
                message.requestId(), message.userId(), message.activityId());
        compensateAndMark(message, "重复下单（用户已有票）", SeckillStatus.FAILED);
        return OrderProcessResult.DUPLICATE;
    }

    private void compensateAndMark(OrderMessage message, String reason, SeckillStatus status) {
        requestMapper.updateStatus(message.requestId(), status.name(), null, reason);
        cacheRequest(message.requestId(), status, null, reason);
        compensationService.rollback(message.requestId(), message.activityId(),
                message.userId(), message.quantity(), reason);
    }

    private void cacheRequest(String requestId, SeckillStatus status, String orderNo, String message) {
        String key = RedisKeys.request(requestId);
        Map<String, String> body = new HashMap<>();
        body.put("status", status.name());
        if (orderNo != null) {
            body.put("orderNo", orderNo);
        }
        if (message != null) {
            body.put("message", message);
        }
        redisTemplate.opsForHash().putAll(key, body);
        redisTemplate.expire(key, Duration.ofSeconds(requestCacheSeconds));
    }
}
