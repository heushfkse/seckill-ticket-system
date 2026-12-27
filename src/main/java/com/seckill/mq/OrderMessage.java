package com.seckill.mq;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 下单消息体：只携带定位信息，消费端自行回查 DB，避免消息即真相。
 */
public record OrderMessage(String requestId, long userId, long activityId, int quantity, String traceId) {

    public Map<String, String> toMap() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("requestId", requestId);
        map.put("userId", String.valueOf(userId));
        map.put("activityId", String.valueOf(activityId));
        map.put("quantity", String.valueOf(quantity));
        map.put("traceId", traceId == null ? "" : traceId);
        return map;
    }

    public static OrderMessage fromMap(Map<String, String> map) {
        return new OrderMessage(
                map.get("requestId"),
                Long.parseLong(map.get("userId")),
                Long.parseLong(map.get("activityId")),
                Integer.parseInt(map.getOrDefault("quantity", "1")),
                map.get("traceId"));
    }
}
