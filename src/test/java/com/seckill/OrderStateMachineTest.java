package com.seckill;

import com.seckill.common.BizException;
import com.seckill.common.OrderState;
import com.seckill.common.ResultCode;
import com.seckill.dto.SeckillResultVO;
import com.seckill.service.OrderService;
import com.seckill.service.SeckillService;
import com.seckill.statemachine.OrderStateMachine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderStateMachineTest extends BaseIntegrationTest {

    @Autowired
    private OrderStateMachine stateMachine;

    @Autowired
    private OrderService orderService;

    @Autowired
    private SeckillService seckillService;

    @Test
    @DisplayName("状态流转表：合法放行、非法拒绝")
    void transitionsShouldFollowTable() {
        assertThat(OrderState.CREATED.canTransitTo(OrderState.PAID)).isTrue();
        assertThat(OrderState.CREATED.canTransitTo(OrderState.CANCELLED)).isTrue();
        assertThat(OrderState.CREATED.canTransitTo(OrderState.TIMEOUT_CLOSED)).isTrue();
        assertThat(OrderState.PAID.canTransitTo(OrderState.REFUNDED)).isTrue();

        assertThat(OrderState.PAID.canTransitTo(OrderState.CREATED)).isFalse();
        assertThat(OrderState.CANCELLED.canTransitTo(OrderState.PAID)).isFalse();
        assertThat(OrderState.TIMEOUT_CLOSED.canTransitTo(OrderState.PAID)).isFalse();
        assertThat(OrderState.REFUNDED.canTransitTo(OrderState.CREATED)).isFalse();
        assertThat(OrderState.CREATED.canTransitTo(OrderState.REFUNDED)).isFalse();

        assertThatThrownBy(() -> stateMachine.assertCanTransit(OrderState.PAID, OrderState.CREATED))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("非法状态流转");
        assertThatThrownBy(() -> stateMachine.assertCanTransit(OrderState.CANCELLED, OrderState.PAID))
                .isInstanceOf(BizException.class);
    }

    @Test
    @DisplayName("支付过期订单：返回 EXPIRED 且订单落为 TIMEOUT_CLOSED，库存归还")
    void payExpiredOrderShouldCloseIt() throws Exception {
        long activityId = seedActivity(1);
        SeckillResultVO accepted = seckillService.seckill(command(activityId, 1L), null);
        assertThat(accepted.status()).isEqualTo("PROCESSING");
        awaitUntil("订单创建", Duration.ofSeconds(30), () -> orderCount(activityId) == 1);

        String orderNo = orderNoOf(activityId, 1L);
        jdbcTemplate.update("UPDATE tb_seckill_order SET expire_at = NOW() - INTERVAL 1 MINUTE WHERE order_no = ?", orderNo);

        assertThatThrownBy(() -> orderService.pay(orderNo))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getResultCode())
                .isEqualTo(ResultCode.EXPIRED);

        assertThat(orderState(orderNo)).isEqualTo(OrderState.TIMEOUT_CLOSED.name());
        assertThat(dbStock(activityId)).isEqualTo(1);
        assertThat(redisStock(activityId)).isEqualTo(1);
        assertThat(rollbackLogCount(accepted.requestId())).isEqualTo(1);
    }

    @Test
    @DisplayName("已支付订单不能取消，必须走退款")
    void paidOrderCanNotBeCancelled() throws Exception {
        long activityId = seedActivity(2);
        seckillService.seckill(command(activityId, 2L), null);
        awaitUntil("订单创建", Duration.ofSeconds(30), () -> orderCount(activityId) == 1);
        String orderNo = orderNoOf(activityId, 2L);

        assertThat(orderService.pay(orderNo).getState()).isEqualTo(OrderState.PAID.name());
        assertThatThrownBy(() -> orderService.cancel(orderNo))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getResultCode())
                .isEqualTo(ResultCode.ILLEGAL_STATE);
        assertThat(orderState(orderNo)).isEqualTo(OrderState.PAID.name());
    }
}
