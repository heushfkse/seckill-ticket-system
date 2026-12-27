package com.seckill.common;

/**
 * 秒杀请求的异步处理状态。
 */
public enum SeckillStatus {
    PROCESSING,
    SUCCESS,
    FAILED,
    SOLD_OUT,
    EXPIRED
}
