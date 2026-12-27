package com.seckill.job;

import com.seckill.common.RedisKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.concurrent.TimeUnit;

/**
 * 定时任务调度入口：测试档通过 app.job.enabled=false 关闭，改由测试直接调用 Job#run()。
 * 多实例部署时用 Redisson 互斥锁避免同一轮任务被重复执行（单实例下等于空转）。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
@ConditionalOnProperty(name = "seckill.job.enabled", havingValue = "true", matchIfMissing = true)
public class JobScheduler {

    private final TimeoutCloseJob timeoutCloseJob;
    private final ReconcileJob reconcileJob;
    private final PendingMessageClaimJob pendingMessageClaimJob;
    private final RedissonClient redissonClient;

    @Scheduled(initialDelay = 5000, fixedDelayString = "${seckill.job.timeout-close-interval-ms:5000}")
    public void timeoutClose() {
        withLock("timeout-close", () -> timeoutCloseJob.run());
    }

    @Scheduled(initialDelay = 10000, fixedDelayString = "${seckill.job.reconcile-interval-ms:60000}")
    public void reconcile() {
        withLock("reconcile", () -> reconcileJob.run());
    }

    @Scheduled(initialDelay = 15000, fixedDelayString = "${seckill.job.pending-claim-interval-ms:30000}")
    public void claimPending() {
        withLock("pending-claim", () -> pendingMessageClaimJob.run());
    }

    private void withLock(String name, Runnable task) {
        RLock lock = redissonClient.getLock(RedisKeys.jobLock(name));
        boolean locked = false;
        try {
            locked = lock.tryLock(0, 30, TimeUnit.SECONDS);
            if (!locked) {
                log.debug("任务 {} 已被其他实例持有，跳过", name);
                return;
            }
            task.run();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.error("定时任务 {} 执行异常", name, e);
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }
}
