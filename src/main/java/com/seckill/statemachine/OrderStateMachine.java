package com.seckill.statemachine;

import com.seckill.common.BizException;
import com.seckill.common.OrderState;
import com.seckill.common.ResultCode;
import com.seckill.mapper.SeckillOrderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 订单状态机：先按显式流转表校验，再用 state=from 的 CAS 更新落库。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderStateMachine {

    private final SeckillOrderMapper orderMapper;

    public void assertCanTransit(OrderState from, OrderState to) {
        if (from == null || !from.canTransitTo(to)) {
            throw new BizException(ResultCode.ILLEGAL_STATE,
                    "非法状态流转: " + from + " -> " + to);
        }
    }

    /**
     * @return true 表示本次由当前线程完成了状态切换
     */
    public boolean transit(long orderId, OrderState from, OrderState to) {
        assertCanTransit(from, to);
        int rows = orderMapper.casState(orderId, from.name(), to.name());
        if (rows == 0) {
            log.info("状态 CAS 未命中 orderId={} from={} to={}", orderId, from, to);
            return false;
        }
        return true;
    }
}
