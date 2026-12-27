package com.seckill.service.impl;

import com.seckill.common.BizException;
import com.seckill.common.RedisKeys;
import com.seckill.common.ResultCode;
import com.seckill.domain.entity.Activity;
import com.seckill.domain.entity.SeckillOrder;
import com.seckill.dto.ActivityStatVO;
import com.seckill.dto.ActivityVO;
import com.seckill.mapper.ActivityMapper;
import com.seckill.mapper.SeckillOrderMapper;
import com.seckill.service.ActivityService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class ActivityServiceImpl implements ActivityService {

    private final ActivityMapper activityMapper;
    private final SeckillOrderMapper orderMapper;
    private final StringRedisTemplate redisTemplate;

    @Value("${seckill.activity-cache-ttl-seconds:5}")
    private long cacheTtlSeconds;

    @Override
    public List<ActivityVO> list() {
        return activityMapper.selectAll().stream().map(this::toVO).toList();
    }

    @Override
    public ActivityVO detail(long activityId) {
        return toVO(getCachedActivity(activityId));
    }

    @Override
    public Activity getCachedActivity(long activityId) {
        String key = RedisKeys.activity(activityId);
        Map<Object, Object> cached = redisTemplate.opsForHash().entries(key);
        if (!cached.isEmpty()) {
            return fromCache(cached);
        }
        Activity activity = activityMapper.selectById(activityId);
        if (activity == null) {
            throw new BizException(ResultCode.NOT_FOUND, "场次不存在: " + activityId);
        }
        redisTemplate.opsForHash().putAll(key, toCacheMap(activity));
        redisTemplate.expire(key, Duration.ofSeconds(cacheTtlSeconds));
        // 库存 key 只在场次缓存回源时预热一次（NX 不覆盖已预扣的值），避免每个请求都多一次 Redis 往返
        redisTemplate.opsForValue().setIfAbsent(RedisKeys.stock(activityId),
                String.valueOf(activity.getStock()));
        return activity;
    }

    @Override
    public ActivityStatVO stat(long activityId) {
        Activity activity = activityMapper.selectById(activityId);
        if (activity == null) {
            throw new BizException(ResultCode.NOT_FOUND, "场次不存在: " + activityId);
        }
        String cachedStock = redisTemplate.opsForValue().get(RedisKeys.stock(activityId));
        Integer redisStock = cachedStock == null ? null : Integer.parseInt(cachedStock);
        int effectiveRedisStock = redisStock == null ? activity.getStock() : redisStock;

        long orderCount = orderMapper.countValidByActivity(activityId);
        Long reserved = redisTemplate.opsForSet().size(RedisKeys.users(activityId));
        long reservedUsers = reserved == null ? 0 : reserved;

        int initial = activity.getInitialStock();
        int soldInDb = initial - activity.getStock();
        int soldInRedis = initial - effectiveRedisStock;
        boolean oversell = activity.getStock() < 0 || orderCount > initial || soldInRedis > initial;
        int oversellQty = Math.max(0, (int) (orderCount - initial)) + Math.max(0, -activity.getStock());
        boolean consistent = effectiveRedisStock == activity.getStock();

        return new ActivityStatVO(activityId, initial, activity.getStock(), redisStock,
                orderCount, reservedUsers, oversell, oversellQty, consistent);
    }

    private ActivityVO toVO(Activity activity) {
        String cachedStock = redisTemplate.opsForValue().get(RedisKeys.stock(activity.getId()));
        Integer redisStock = cachedStock == null ? activity.getStock() : Integer.parseInt(cachedStock);
        boolean inWindow = activity.inWindow(LocalDateTime.now());
        return new ActivityVO(activity.getId(), activity.getName(), activity.getPrice(),
                activity.getStock(), activity.getInitialStock(), redisStock,
                activity.getStartTime(), activity.getEndTime(), inWindow, inWindow && redisStock > 0);
    }

    private Map<String, String> toCacheMap(Activity activity) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("id", String.valueOf(activity.getId()));
        map.put("name", activity.getName());
        map.put("price", activity.getPrice().toPlainString());
        map.put("stock", String.valueOf(activity.getStock()));
        map.put("initialStock", String.valueOf(activity.getInitialStock()));
        map.put("startTime", activity.getStartTime().toString());
        map.put("endTime", activity.getEndTime().toString());
        return map;
    }

    private Activity fromCache(Map<Object, Object> cached) {
        Activity activity = new Activity();
        activity.setId(Long.parseLong(String.valueOf(cached.get("id"))));
        activity.setName(String.valueOf(cached.get("name")));
        activity.setPrice(new java.math.BigDecimal(String.valueOf(cached.get("price"))));
        activity.setStock(Integer.parseInt(String.valueOf(cached.get("stock"))));
        activity.setInitialStock(Integer.parseInt(String.valueOf(cached.get("initialStock"))));
        activity.setStartTime(LocalDateTime.parse(String.valueOf(cached.get("startTime"))));
        activity.setEndTime(LocalDateTime.parse(String.valueOf(cached.get("endTime"))));
        return activity;
    }

    /**
     * 供测试与运维使用：清理场次缓存。
     */
    public void evictCache(long activityId) {
        redisTemplate.delete(RedisKeys.activity(activityId));
    }

    /**
     * 供测试断言复用：按订单号取订单。
     */
    public SeckillOrder orderOf(String orderNo) {
        return orderMapper.selectByOrderNo(orderNo);
    }
}
