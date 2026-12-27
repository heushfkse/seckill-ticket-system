package com.seckill.service.impl;

import com.seckill.common.BizException;
import com.seckill.common.OrderState;
import com.seckill.common.ResultCode;
import com.seckill.domain.entity.SeckillOrder;
import com.seckill.mapper.ActivityMapper;
import com.seckill.mapper.SeckillOrderMapper;
import com.seckill.service.CompensationService;
import com.seckill.service.OrderService;
import com.seckill.statemachine.OrderStateMachine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private final SeckillOrderMapper orderMapper;
    private final ActivityMapper activityMapper;
    private final OrderStateMachine stateMachine;
    private final CompensationService compensationService;

    @Override
    public SeckillOrder pay(String orderNo) {
        SeckillOrder order = get(orderNo);
        if (!OrderState.CREATED.name().equals(order.getState())) {
            throw new BizException(ResultCode.ILLEGAL_STATE, "订单当前状态不可支付: " + order.getState());
        }
        if (order.getExpireAt().isBefore(LocalDateTime.now())) {
            // 过期订单先关单归还库存，再返回过期，避免用户支付到已释放的票
            closeExpired(order);
            throw new BizException(ResultCode.EXPIRED, "订单已过期关闭");
        }
        if (!stateMachine.transit(order.getId(), OrderState.CREATED, OrderState.PAID)) {
            throw new BizException(ResultCode.ILLEGAL_STATE, "订单状态已变更，请刷新后重试");
        }
        log.info("支付成功 orderNo={} userId={} activityId={}", orderNo, order.getUserId(), order.getActivityId());
        return orderMapper.selectByOrderNo(orderNo);
    }

    @Override
    public SeckillOrder cancel(String orderNo) {
        SeckillOrder order = get(orderNo);
        if (!OrderState.CREATED.name().equals(order.getState())) {
            throw new BizException(ResultCode.ILLEGAL_STATE, "仅 CREATED 订单可取消，当前: " + order.getState());
        }
        if (!close(order, OrderState.CANCELLED)) {
            throw new BizException(ResultCode.ILLEGAL_STATE, "取消失败，订单状态已变更");
        }
        log.info("取消订单成功 orderNo={}", orderNo);
        return orderMapper.selectByOrderNo(orderNo);
    }

    @Override
    public SeckillOrder get(String orderNo) {
        SeckillOrder order = orderMapper.selectByOrderNo(orderNo);
        if (order == null) {
            throw new BizException(ResultCode.NOT_FOUND, "订单不存在: " + orderNo);
        }
        return order;
    }

    @Override
    public List<SeckillOrder> listByUser(long userId) {
        return orderMapper.selectByUser(userId);
    }

    @Override
    public boolean closeExpired(SeckillOrder order) {
        return close(order, OrderState.TIMEOUT_CLOSED);
    }

    /**
     * 关单闭环：状态 CAS 是唯一开关，只有 CAS 成功的那一次才会归还库存，
     * Redis 侧的归还再由 stock_log 唯一键幂等，因此重复执行不会重复加库存。
     */
    private boolean close(SeckillOrder order, OrderState target) {
        if (!stateMachine.transit(order.getId(), OrderState.CREATED, target)) {
            return false;
        }
        int restored = activityMapper.restoreStock(order.getActivityId(), 1);
        if (restored == 0) {
            log.warn("DB 库存归还未命中（可能已满） orderNo={} activityId={}", order.getOrderNo(), order.getActivityId());
        }
        compensationService.rollback(order.getRequestId(), order.getActivityId(), order.getUserId(), 1, target.name());
        return true;
    }
}
