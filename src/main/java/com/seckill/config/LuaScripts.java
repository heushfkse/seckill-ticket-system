package com.seckill.config;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

/**
 * 集中加载 Lua 脚本，避免多处 new DefaultRedisScript 与 bean 注入歧义。
 */
@Component
public class LuaScripts {

    /** 原子预扣：返回剩余库存 / -1 库存不足 / -2 用户重复 */
    public final DefaultRedisScript<Long> reserve = load("lua/seckill_reserve.lua");

    /** 补偿回滚：返回归还后的库存 */
    public final DefaultRedisScript<Long> rollback = load("lua/seckill_rollback.lua");

    /** 滑动窗口限流：返回窗口内计数 / -1 被拒绝 */
    public final DefaultRedisScript<Long> rateLimit = load("lua/rate_limit_sliding.lua");

    private static DefaultRedisScript<Long> load(String path) {
        DefaultRedisScript<Long> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource(path));
        script.setResultType(Long.class);
        return script;
    }
}
