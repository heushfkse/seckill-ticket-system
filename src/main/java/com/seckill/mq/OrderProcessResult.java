package com.seckill.mq;

/**
 * 消费结果：SKIP 表示幂等跳过（已是终态），RETRY 表示可重试失败（未做补偿）。
 */
public enum OrderProcessResult {
    SUCCESS,
    SOLD_OUT,
    DUPLICATE,
    SKIP,
    RETRY
}
