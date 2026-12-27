package com.seckill.service;

import com.seckill.mq.OrderMessage;
import com.seckill.mq.OrderProcessResult;

public interface OrderProcessor {

    OrderProcessResult process(OrderMessage message);

    /**
     * 重试耗尽后的终态处理：补偿 Redis + 标记请求 FAILED。
     */
    void fail(OrderMessage message, String reason);
}
