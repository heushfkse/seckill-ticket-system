package com.seckill.common;

/**
 * Redis Key 统一出口，避免散落的字符串拼接。
 */
public final class RedisKeys {

    private RedisKeys() {
    }

    public static String stock(long activityId) {
        return "seckill:stock:" + activityId;
    }

    public static String users(long activityId) {
        return "seckill:users:" + activityId;
    }

    public static String request(String requestId) {
        return "seckill:req:" + requestId;
    }

    public static String idem(long userId, long activityId) {
        return "seckill:idem:" + userId + ":" + activityId;
    }

    public static String idemKey(String idempotencyKey) {
        return "seckill:idem:key:" + idempotencyKey;
    }

    public static String activity(long activityId) {
        return "seckill:activity:" + activityId;
    }

    public static String retry(String requestId) {
        return "seckill:retry:" + requestId;
    }

    public static String rateLimit(String dimension, String scope, String method) {
        return "seckill:rl:" + dimension + ":" + scope + ":" + method;
    }

    public static String jobLock(String name) {
        return "seckill:job:" + name;
    }
}
