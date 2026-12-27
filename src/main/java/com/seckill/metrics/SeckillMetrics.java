package com.seckill.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 业务指标出口：请求结果分布、订单创建、补偿、限流拒绝、耗时分布、库存漂移。
 */
@Component
public class SeckillMetrics {

    public static final String REQUESTS = "seckill.requests";
    private static final String TIMER = "seckill.request.duration";

    private final MeterRegistry registry;
    private final Timer requestTimer;
    private final Map<Long, AtomicInteger> driftGauges = new ConcurrentHashMap<>();

    public SeckillMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.requestTimer = Timer.builder(TIMER)
                .description("秒杀下单接口耗时")
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry);
    }

    public void recordRequest(String result, long nanos) {
        registry.counter(REQUESTS, "result", result).increment();
        requestTimer.record(nanos, TimeUnit.NANOSECONDS);
    }

    public void orderCreated() {
        registry.counter("seckill.orders.created").increment();
    }

    public void compensation(String reason) {
        registry.counter("seckill.compensations", "reason", reason).increment();
    }

    public void rateLimited() {
        registry.counter("seckill.ratelimit.rejected").increment();
    }

    public void mqRetry() {
        registry.counter("seckill.mq.retry").increment();
    }

    public void mqDlq() {
        registry.counter("seckill.mq.dlq").increment();
    }

    public void recordDrift(long activityId, int drift) {
        AtomicInteger holder = driftGauges.computeIfAbsent(activityId, id -> {
            AtomicInteger value = new AtomicInteger(0);
            Gauge.builder("seckill.stock.drift", value, AtomicInteger::get)
                    .description("Redis 库存 - DB 库存")
                    .tag("activity", String.valueOf(id))
                    .register(registry);
            return value;
        });
        holder.set(drift);
    }

    public Map<String, Object> summary() {
        Map<String, Object> result = new LinkedHashMap<>();

        Map<String, Double> byResult = new TreeMap<>();
        double total = 0;
        for (Counter counter : registry.find(REQUESTS).counters()) {
            String tag = counter.getId().getTag("result");
            if (tag == null) {
                continue;
            }
            byResult.put(tag, counter.count());
            total += counter.count();
        }
        Map<String, Object> requests = new LinkedHashMap<>();
        requests.put("total", total);
        requests.put("byResult", byResult);
        result.put("requests", requests);

        result.put("ordersCreated", count("seckill.orders.created"));
        result.put("compensations", count("seckill.compensations"));
        result.put("rateLimited", count("seckill.ratelimit.rejected"));
        result.put("mqRetry", count("seckill.mq.retry"));
        result.put("mqDlq", count("seckill.mq.dlq"));

        Timer timer = registry.find(TIMER).timer();
        Map<String, Object> latency = new LinkedHashMap<>();
        if (timer != null && timer.count() > 0) {
            latency.put("count", timer.count());
            latency.put("meanMs", round(timer.mean(TimeUnit.MILLISECONDS)));
            latency.put("maxMs", round(timer.max(TimeUnit.MILLISECONDS)));
            latency.put("p50Ms", round(timer.percentile(0.5, TimeUnit.MILLISECONDS)));
            latency.put("p95Ms", round(timer.percentile(0.95, TimeUnit.MILLISECONDS)));
            latency.put("p99Ms", round(timer.percentile(0.99, TimeUnit.MILLISECONDS)));
        } else {
            latency.put("count", 0);
        }
        result.put("latency", latency);
        return result;
    }

    private double count(String name) {
        Counter counter = registry.find(name).counter();
        return counter == null ? 0 : counter.count();
    }

    private double round(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            return 0;
        }
        return Math.round(v * 100) / 100.0;
    }
}
