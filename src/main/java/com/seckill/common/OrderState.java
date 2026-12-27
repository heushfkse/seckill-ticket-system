package com.seckill.common;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 订单状态机：显式声明合法流转，非法流转一律拒绝。
 * CREATED --PAY--> PAID --REFUND--> REFUNDED
 * CREATED --CANCEL--> CANCELLED
 * CREATED --超时/取消--> TIMEOUT_CLOSED
 */
public enum OrderState {

    CREATED,
    PAID,
    CANCELLED,
    TIMEOUT_CLOSED,
    REFUNDED;

    private static final Map<OrderState, Set<OrderState>> TRANSITIONS = new EnumMap<>(OrderState.class);

    static {
        TRANSITIONS.put(CREATED, EnumSet.of(PAID, CANCELLED, TIMEOUT_CLOSED));
        TRANSITIONS.put(PAID, EnumSet.of(REFUNDED));
        TRANSITIONS.put(CANCELLED, Collections.emptySet());
        TRANSITIONS.put(TIMEOUT_CLOSED, Collections.emptySet());
        TRANSITIONS.put(REFUNDED, Collections.emptySet());
    }

    public boolean canTransitTo(OrderState target) {
        if (target == null) {
            return false;
        }
        return TRANSITIONS.getOrDefault(this, Collections.emptySet()).contains(target);
    }

    public boolean isFinal() {
        return TRANSITIONS.getOrDefault(this, Collections.emptySet()).isEmpty();
    }
}
