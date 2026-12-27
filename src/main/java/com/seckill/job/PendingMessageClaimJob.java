package com.seckill.job;

import com.seckill.mq.OrderStreamConsumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * XPENDING + XCLAIM 兜底：消费者崩溃导致消息一直 Pending 时，超过 idle 阈值后重新认领并处理。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PendingMessageClaimJob {

    private final StringRedisTemplate redisTemplate;
    private final OrderStreamConsumer orderStreamConsumer;

    @Value("${seckill.order.stream:seckill:stream:order}")
    private String stream;

    @Value("${seckill.order.group:order-consumers}")
    private String group;

    @Value("${seckill.order.consumer:consumer-1}")
    private String consumerName;

    @Value("${seckill.job.pending-idle-seconds:30}")
    private long pendingIdleSeconds;

    public int run() {
        PendingMessages pending = redisTemplate.opsForStream()
                .pending(stream, group, Range.unbounded(), 100);
        if (pending == null || pending.isEmpty()) {
            return 0;
        }
        long thresholdMillis = Duration.ofSeconds(pendingIdleSeconds).toMillis();
        List<RecordId> claimIds = new ArrayList<>();
        for (PendingMessage p : pending) {
            if (p.getElapsedTimeSinceLastDelivery().toMillis() >= thresholdMillis) {
                claimIds.add(p.getId());
            }
        }
        if (claimIds.isEmpty()) {
            return 0;
        }
        List<MapRecord<String, Object, Object>> claimed = redisTemplate.opsForStream()
                .claim(stream, group, consumerName, Duration.ofSeconds(pendingIdleSeconds),
                        claimIds.toArray(new RecordId[0]));
        if (claimed == null || claimed.isEmpty()) {
            return 0;
        }
        for (MapRecord<String, Object, Object> record : claimed) {
            log.warn("认领超时未 ack 消息 msgId={}", record.getId());
            orderStreamConsumer.reprocess(cast(record));
        }
        return claimed.size();
    }

    @SuppressWarnings("unchecked")
    private MapRecord<String, String, String> cast(MapRecord<String, Object, Object> record) {
        return (MapRecord<String, String, String>) (MapRecord<?, ?, ?>) record;
    }
}
