package com.seckill.service.impl;

import com.seckill.common.RedisKeys;
import com.seckill.config.LuaScripts;
import com.seckill.domain.entity.Activity;
import com.seckill.domain.entity.StockLog;
import com.seckill.mapper.ActivityMapper;
import com.seckill.mapper.StockLogMapper;
import com.seckill.metrics.SeckillMetrics;
import com.seckill.service.CompensationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class CompensationServiceImpl implements CompensationService {

    private final StockLogMapper stockLogMapper;
    private final ActivityMapper activityMapper;
    private final StringRedisTemplate redisTemplate;
    private final LuaScripts scripts;
    private final SeckillMetrics metrics;

    @Override
    public boolean rollback(String requestId, long activityId, long userId, int qty, String reason) {
        StockLog logRow = new StockLog();
        logRow.setActivityId(activityId);
        logRow.setRequestId(requestId);
        logRow.setUserId(userId);
        logRow.setType(StockLog.TYPE_ROLLBACK);
        logRow.setQty(qty);
        try {
            stockLogMapper.insert(logRow);
        } catch (DuplicateKeyException e) {
            // (request_id, ROLLBACK) 已存在说明补偿执行过，直接跳过，避免重复加库存
            log.info("补偿已执行，幂等跳过 requestId={} reason={}", requestId, reason);
            return false;
        }

        Activity activity = activityMapper.selectById(activityId);
        int initial = activity == null ? qty : activity.getInitialStock();
        Long stock = redisTemplate.execute(scripts.rollback,
                List.of(RedisKeys.stock(activityId), RedisKeys.users(activityId)),
                String.valueOf(userId), String.valueOf(qty), String.valueOf(initial));

        metrics.compensation(reason);
        log.warn("Redis 补偿完成 requestId={} activityId={} reason={} redisStock={}",
                requestId, activityId, reason, stock);
        return true;
    }
}
