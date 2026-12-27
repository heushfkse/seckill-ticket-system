package com.seckill;

import com.seckill.dto.SeckillResultVO;
import com.seckill.service.SeckillService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotencyIT extends BaseIntegrationTest {

    @Autowired
    private SeckillService seckillService;

    @Test
    @DisplayName("同一用户20线程并发、各自不同 Idempotency-Key：只允许出1单")
    void sameUserShouldOnlyGetOneOrder() throws Exception {
        long activityId = seedActivity(100);
        long userId = 777L;
        int threads = 20;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch ready = new CountDownLatch(threads);
        List<SeckillResultVO> results = new CopyOnWriteArrayList<>();
        AtomicInteger nonDuplicate = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            String idempotencyKey = "ik-" + userId + "-" + i;
            pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(10, TimeUnit.SECONDS);
                    SeckillResultVO vo = seckillService.seckill(command(activityId, userId), idempotencyKey);
                    results.add(vo);
                    if (!vo.duplicate()) {
                        nonDuplicate.incrementAndGet();
                    }
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
        }
        ready.await(20, TimeUnit.SECONDS);
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(60, TimeUnit.SECONDS)).isTrue();

        assertThat(results).hasSize(threads);
        assertThat(nonDuplicate.get()).as("只有一个线程能真正抢到").isEqualTo(1);

        awaitUntil("订单落库", Duration.ofSeconds(30), () -> orderCount(activityId) == 1);
        // 再等 1 秒确认没有第二单插入
        Thread.sleep(1000);

        assertThat(orderCount(activityId)).isEqualTo(1);
        Long requestRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tb_seckill_request WHERE user_id = ? AND activity_id = ?",
                Long.class, userId, activityId);
        assertThat(requestRows).as("同一用户只应有一条请求流水").isEqualTo(1);

        // 所有返回的 requestId 必须收敛到同一个
        assertThat(results.stream().map(SeckillResultVO::requestId).distinct().count()).isEqualTo(1);
        assertThat(redisStock(activityId)).isEqualTo(99);
    }
}
