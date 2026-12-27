package com.seckill.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class RedisStreamOrderPublisher implements OrderMessagePublisher {

    private final StringRedisTemplate redisTemplate;

    @Value("${seckill.order.stream:seckill:stream:order}")
    private String stream;

    @Value("${seckill.order.dlq-stream:seckill:stream:order:dlq}")
    private String dlqStream;

    @Override
    public void send(OrderMessage message) {
        RecordId id = redisTemplate.opsForStream().add(
                StreamRecords.mapBacked(message.toMap()).withStreamKey(stream));
        log.info("下单消息入队 requestId={} userId={} activityId={} msgId={}",
                message.requestId(), message.userId(), message.activityId(), id);
    }

    @Override
    public void sendToDlq(OrderMessage message, String reason) {
        Map<String, String> body = new LinkedHashMap<>(message.toMap());
        body.put("reason", reason == null ? "" : reason);
        body.put("failedAt", String.valueOf(System.currentTimeMillis()));
        RecordId id = redisTemplate.opsForStream().add(
                StreamRecords.mapBacked(body).withStreamKey(dlqStream));
        log.error("消息进入死信队列 requestId={} reason={} msgId={}", message.requestId(), reason, id);
    }
}
