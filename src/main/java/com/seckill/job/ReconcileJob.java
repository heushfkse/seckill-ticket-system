package com.seckill.job;

import com.seckill.common.RedisKeys;
import com.seckill.domain.entity.Activity;
import com.seckill.mapper.ActivityMapper;
import com.seckill.mapper.SeckillRequestMapper;
import com.seckill.metrics.SeckillMetrics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 对账兜底：Redis 与 DB 库存不一致时告警并尝试以 DB 为准修复。
 * 有 PROCESSING 请求在飞时不修复，避免把"预扣已发生、DB 尚未扣减"的正常中间态误判为脏数据。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReconcileJob {

    private final ActivityMapper activityMapper;
    private final SeckillRequestMapper requestMapper;
    private final StringRedisTemplate redisTemplate;
    private final SeckillMetrics metrics;

    public int run() {
        int repaired = 0;
        for (Activity activity : activityMapper.selectOngoing()) {
            String cached = redisTemplate.opsForValue().get(RedisKeys.stock(activity.getId()));
            if (cached == null) {
                continue;
            }
            int redisStock = Integer.parseInt(cached);
            int dbStock = activity.getStock();
            int drift = redisStock - dbStock;
            metrics.recordDrift(activity.getId(), drift);
            if (drift == 0) {
                continue;
            }
            long processing = requestMapper.countProcessing(activity.getId());
            log.warn("库存对账不一致 activityId={} redisStock={} dbStock={} drift={} processingRequests={}",
                    activity.getId(), redisStock, dbStock, drift, processing);
            if (processing == 0) {
                redisTemplate.opsForValue().set(RedisKeys.stock(activity.getId()), String.valueOf(dbStock));
                repaired++;
                log.warn("已按 DB 修复 Redis 库存 activityId={} -> {}", activity.getId(), dbStock);
            }
        }
        return repaired;
    }
}
