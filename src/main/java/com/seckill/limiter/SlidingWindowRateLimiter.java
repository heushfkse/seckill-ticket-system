package com.seckill.limiter;

import com.seckill.config.LuaScripts;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 基于 ZSET + Lua 的滑动窗口限流，窗口内计数与写入在同一段脚本内完成，保证原子性。
 */
@Component
@RequiredArgsConstructor
public class SlidingWindowRateLimiter {

    private final StringRedisTemplate redisTemplate;
    private final LuaScripts scripts;

    public boolean tryAcquire(String key, int limit, long windowMs) {
        long now = System.currentTimeMillis();
        String member = now + "-" + ThreadLocalRandom.current().nextLong();
        Long result = redisTemplate.execute(scripts.rateLimit, List.of(key),
                String.valueOf(now), String.valueOf(windowMs), String.valueOf(limit), member);
        return result != null && result > 0;
    }
}
