package com.seckill.mq;

import com.seckill.common.RedisKeys;
import com.seckill.metrics.SeckillMetrics;
import com.seckill.service.OrderProcessor;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.stream.StreamListener;
import org.springframework.data.redis.stream.StreamMessageListenerContainer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Redis Stream 消费者：使用 receive(XREADGROUP) 而非 receiveAutoAck，由业务处理完显式 XACK。
 * 失败消息按 requestId 累计重试次数，超过上限进 DLQ。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderStreamConsumer implements InitializingBean {

    private final StringRedisTemplate redisTemplate;
    private final OrderProcessor processor;
    private final OrderMessagePublisher publisher;
    private final SeckillMetrics metrics;

    @Value("${seckill.order.stream:seckill:stream:order}")
    private String stream;

    @Value("${seckill.order.group:order-consumers}")
    private String group;

    @Value("${seckill.order.consumer:consumer-1}")
    private String consumerName;

    @Value("${seckill.order.max-retry:3}")
    private int maxRetry;

    @Value("${seckill.order.batch-size:16}")
    private int batchSize;

    @Value("${seckill.order.poll-timeout-ms:1000}")
    private long pollTimeoutMs;

    private StreamMessageListenerContainer<String, MapRecord<String, String, String>> container;
    private ExecutorService executor;

    @Override
    public void afterPropertiesSet() {
        ensureStreamAndGroup();

        executor = Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r, "order-consumer");
            t.setDaemon(true);
            return t;
        });

        StreamMessageListenerContainer.StreamMessageListenerContainerOptions<String, MapRecord<String, String, String>> options =
                StreamMessageListenerContainer.StreamMessageListenerContainerOptions.builder()
                        .batchSize(batchSize)
                        .pollTimeout(Duration.ofMillis(pollTimeoutMs))
                        .executor(executor)
                        .build();

        container = StreamMessageListenerContainer.create(redisTemplate.getConnectionFactory(), options);
        StreamListener<String, MapRecord<String, String, String>> listener = record ->
                handle(record.getValue(), record.getId());
        container.receive(Consumer.from(group, consumerName),
                StreamOffset.create(stream, ReadOffset.lastConsumed()), listener);
        container.start();
        log.info("Redis Stream 消费者启动 stream={} group={} consumer={}", stream, group, consumerName);
    }

    @PreDestroy
    public void stop() {
        if (container != null) {
            container.stop();
        }
        if (executor != null) {
            executor.shutdown();
        }
    }

    private void handle(Map<String, String> body, RecordId recordId) {
        try {
            OrderMessage message = OrderMessage.fromMap(body);
            OrderProcessResult result = processor.process(message);
            if (result == OrderProcessResult.RETRY) {
                retryOrDlq(message);
            }
            acknowledge(recordId);
        } catch (Exception e) {
            log.error("消费异常 msgId={}", recordId, e);
            acknowledge(recordId);
        }
    }

    private void acknowledge(RecordId recordId) {
        Long acked = redisTemplate.opsForStream().acknowledge(stream, group, recordId);
        log.debug("XACK stream={} msgId={} acked={}", stream, recordId, acked);
    }

    private void retryOrDlq(OrderMessage message) {
        String retryKey = RedisKeys.retry(message.requestId());
        Long attempt = redisTemplate.opsForValue().increment(retryKey);
        redisTemplate.expire(retryKey, Duration.ofHours(1));
        if (attempt != null && attempt <= maxRetry) {
            metrics.mqRetry();
            log.warn("消息重投 requestId={} attempt={}", message.requestId(), attempt);
            publisher.send(message);
            return;
        }
        metrics.mqDlq();
        processor.fail(message, "重试 " + maxRetry + " 次仍失败");
        publisher.sendToDlq(message, "重试次数超限");
        redisTemplate.delete(retryKey);
    }

    /**
     * 供 XPENDING/XCLAIM 兜底任务复用：处理被重新认领的消息并 ack。
     */
    public void reprocess(MapRecord<String, String, String> record) {
        handle(record.getValue(), record.getId());
    }

    /**
     * Redis 5 的 XGROUP CREATE 不支持 MKSTREAM，流不存在时先造一条引导消息再创建组。
     * 测试里 FLUSHDB 之后也需要重新建组。
     */
    public void ensureStreamAndGroup() {
        try {
            redisTemplate.opsForStream().createGroup(stream, ReadOffset.from("0"), group);
            log.info("创建消费者组 {} on {}", group, stream);
        } catch (Exception e) {
            if (hasCauseMessage(e, "BUSYGROUP")) {
                log.info("消费者组已存在 {} on {}", group, stream);
                return;
            }
            // 流不存在时 Redis 5 无法建组：先写一条引导消息，再建组并删除
            RecordId bootstrap = redisTemplate.opsForStream().add(
                    StreamRecords.mapBacked(Map.of("bootstrap", "1")).withStreamKey(stream));
            try {
                redisTemplate.opsForStream().createGroup(stream, ReadOffset.from("0"), group);
            } catch (Exception ex) {
                if (!hasCauseMessage(ex, "BUSYGROUP")) {
                    throw ex;
                }
            }
            redisTemplate.opsForStream().delete(stream, bootstrap);
            log.info("流不存在，已创建 {} 与消费者组 {}", stream, group);
        }
    }

    private boolean hasCauseMessage(Throwable throwable, String keyword) {
        for (Throwable t = throwable; t != null; t = t.getCause()) {
            if (t.getMessage() != null && t.getMessage().contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
