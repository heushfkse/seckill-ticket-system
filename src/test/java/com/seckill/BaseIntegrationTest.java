package com.seckill;

import com.seckill.domain.entity.Activity;
import com.seckill.dto.SeckillCommand;
import com.seckill.mapper.ActivityMapper;
import com.seckill.mq.OrderStreamConsumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 集成测试基类：真实 MySQL(seckill_test) + 真实 Redis(database 1)，不使用 H2 与 mock。
 */
@SpringBootTest
@ActiveProfiles("test")
public abstract class BaseIntegrationTest {

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @Autowired
    protected StringRedisTemplate redisTemplate;

    @Autowired
    protected ActivityMapper activityMapper;

    @Autowired
    protected OrderStreamConsumer orderStreamConsumer;

    @BeforeEach
    void cleanBeforeEach() {
        cleanAll();
    }

    @AfterEach
    void cleanAfterEach() {
        cleanAll();
    }

    protected void cleanAll() {
        jdbcTemplate.update("DELETE FROM tb_stock_log");
        jdbcTemplate.update("DELETE FROM tb_seckill_order");
        jdbcTemplate.update("DELETE FROM tb_seckill_request");
        jdbcTemplate.update("DELETE FROM tb_activity");
        try (RedisConnection connection = redisTemplate.getConnectionFactory().getConnection()) {
            connection.serverCommands().flushDb();
        }
        // FLUSHDB 会连带删除 Stream 与消费者组，这里重建，保证后续消息能被消费
        orderStreamConsumer.ensureStreamAndGroup();
    }

    protected long seedActivity(int stock) {
        Activity activity = new Activity();
        activity.setName("集成测试场次-" + stock);
        activity.setPrice(new BigDecimal("100.00"));
        activity.setStock(stock);
        activity.setInitialStock(stock);
        activity.setStartTime(LocalDateTime.now().minusHours(1));
        activity.setEndTime(LocalDateTime.now().plusHours(1));
        activity.setVersion(0);
        activityMapper.insert(activity);
        return activity.getId();
    }

    protected SeckillCommand command(long activityId, long userId) {
        SeckillCommand command = new SeckillCommand();
        command.setActivityId(activityId);
        command.setUserId(userId);
        command.setQuantity(1);
        return command;
    }

    protected long orderCount(long activityId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tb_seckill_order WHERE activity_id = ?", Long.class, activityId);
        return count == null ? 0 : count;
    }

    protected String orderState(String orderNo) {
        return jdbcTemplate.queryForObject(
                "SELECT state FROM tb_seckill_order WHERE order_no = ?", String.class, orderNo);
    }

    protected String orderNoOf(long activityId, long userId) {
        return jdbcTemplate.queryForObject(
                "SELECT order_no FROM tb_seckill_order WHERE activity_id = ? AND user_id = ?",
                String.class, activityId, userId);
    }

    protected int dbStock(long activityId) {
        Integer stock = jdbcTemplate.queryForObject(
                "SELECT stock FROM tb_activity WHERE id = ?", Integer.class, activityId);
        return stock == null ? -1 : stock;
    }

    protected int redisStock(long activityId) {
        String value = redisTemplate.opsForValue().get("seckill:stock:" + activityId);
        return value == null ? -1 : Integer.parseInt(value);
    }

    protected long rollbackLogCount(String requestId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM tb_stock_log WHERE request_id = ? AND type = 'ROLLBACK'",
                Long.class, requestId);
        return count == null ? 0 : count;
    }

    protected void awaitUntil(String description, Duration timeout, Supplier<Boolean> condition) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(condition.get())) {
                return;
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
        assertThat(condition.get()).as("等待超时: " + description).isTrue();
    }
}
