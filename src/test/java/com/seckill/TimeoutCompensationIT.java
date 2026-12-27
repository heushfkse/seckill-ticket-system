package com.seckill;

import com.seckill.common.OrderState;
import com.seckill.dto.SeckillResultVO;
import com.seckill.job.TimeoutCloseJob;
import com.seckill.service.SeckillService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class TimeoutCompensationIT extends BaseIntegrationTest {

    @Autowired
    private SeckillService seckillService;

    @Autowired
    private TimeoutCloseJob timeoutCloseJob;

    @Test
    @DisplayName("超时关单：DB/Redis 库存双恢复，重复执行不重复加库存")
    void timeoutCloseShouldRestoreStockExactlyOnce() throws Exception {
        long activityId = seedActivity(1);
        SeckillResultVO accepted = seckillService.seckill(command(activityId, 9L), null);
        awaitUntil("订单创建", Duration.ofSeconds(30), () -> orderCount(activityId) == 1);
        String orderNo = orderNoOf(activityId, 9L);

        assertThat(dbStock(activityId)).isZero();
        assertThat(redisStock(activityId)).isZero();

        jdbcTemplate.update("UPDATE tb_seckill_order SET expire_at = NOW() - INTERVAL 1 MINUTE WHERE order_no = ?", orderNo);

        int closed = timeoutCloseJob.run();
        assertThat(closed).isEqualTo(1);
        assertThat(orderState(orderNo)).isEqualTo(OrderState.TIMEOUT_CLOSED.name());
        assertThat(dbStock(activityId)).as("DB 库存已归还").isEqualTo(1);
        assertThat(redisStock(activityId)).as("Redis 库存已归还").isEqualTo(1);
        assertThat(rollbackLogCount(accepted.requestId())).isEqualTo(1);

        // 再跑一次：CAS 已经失败，不会重复加库存
        int closedAgain = timeoutCloseJob.run();
        assertThat(closedAgain).isZero();
        assertThat(dbStock(activityId)).isEqualTo(1);
        assertThat(redisStock(activityId)).isEqualTo(1);
        assertThat(rollbackLogCount(accepted.requestId())).isEqualTo(1);
    }
}
