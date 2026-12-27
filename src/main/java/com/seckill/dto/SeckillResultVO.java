package com.seckill.dto;

/**
 * 秒杀接口返回：requestId 用于轮询结果，status 为当前处理状态。
 */
public record SeckillResultVO(String requestId, String status, String orderNo, String message, boolean duplicate) {
}
