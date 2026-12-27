package com.seckill.dto;

/**
 * 场次对账口径：
 * dbStock      DB 剩余库存（最终真相）
 * redisStock   Redis 预扣后的剩余库存
 * orderCount   有效订单数（CREATED/PAID）
 * reservedUsers Redis 用户占位数（SCARD）
 * oversell     是否超卖：dbStock<0 或 出票数超过初始库存 或 Redis 售出数超过初始库存
 * oversellQty  超卖数量
 * consistent   Redis 库存与 DB 库存是否一致
 */
public record ActivityStatVO(long activityId,
                             int initialStock,
                             int dbStock,
                             Integer redisStock,
                             long orderCount,
                             long reservedUsers,
                             boolean oversell,
                             int oversellQty,
                             boolean consistent) {
}
