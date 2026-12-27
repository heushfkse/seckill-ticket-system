package com.seckill;

import com.seckill.dto.ActivityStatVO;
import com.seckill.dto.SeckillResultVO;
import com.seckill.service.ActivityService;
import com.seckill.service.SeckillService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class SeckillConcurrencyIT extends BaseIntegrationTest {

    @Autowired
    private SeckillService seckillService;

    @Autowired
    private ActivityService activityService;

    @Test
    @DisplayName("库存100 / 200用户 200线程并发：不超卖，恰好100单")
    void concurrentSeckillShouldNotOversell() throws Exception {
        int stock = 100;
        int users = 200;
        long activityId = seedActivity(stock);

        ExecutorService pool = Executors.newFixedThreadPool(users);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch ready = new CountDownLatch(users);
        List<Future<SeckillResultVO>> futures = new ArrayList<>(users);

        AtomicLong accepted = new AtomicLong();
        AtomicLong soldOut = new AtomicLong();
        for (int i = 0; i < users; i++) {
            long userId = 1000 + i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                SeckillResultVO vo = seckillService.seckill(command(activityId, userId), null);
                if ("PROCESSING".equals(vo.status())) {
                    accepted.incrementAndGet();
                } else if ("SOLD_OUT".equals(vo.status())) {
                    soldOut.incrementAndGet();
                }
                return vo;
            }));
        }
        ready.await(20, TimeUnit.SECONDS);
        long begin = System.currentTimeMillis();
        start.countDown();
        for (Future<SeckillResultVO> future : futures) {
            future.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();
        long cost = System.currentTimeMillis() - begin;

        assertThat(accepted.get()).as("预扣成功数应等于库存").isEqualTo(stock);
        assertThat(soldOut.get()).as("其余全部售罄").isEqualTo(users - stock);

        // 异步下单最终一致
        awaitUntil("异步订单全部落库", Duration.ofSeconds(30),
                () -> orderCount(activityId) == stock);

        assertThat(orderCount(activityId)).isEqualTo(stock);
        assertThat(dbStock(activityId)).isZero();
        assertThat(redisStock(activityId)).isZero();

        ActivityStatVO stat = activityService.stat(activityId);
        assertThat(stat.oversell()).as("不得超卖").isFalse();
        assertThat(stat.oversellQty()).isZero();
        assertThat(stat.orderCount()).isEqualTo(stock);
        assertThat(stat.reservedUsers()).isEqualTo(stock);
        assertThat(stat.consistent()).isTrue();

        System.out.printf("并发压测完成：200 线程 / 100 库存，耗时 %d ms，接受 %d，售罄 %d%n",
                cost, accepted.get(), soldOut.get());
    }
}
