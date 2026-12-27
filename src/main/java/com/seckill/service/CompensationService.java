package com.seckill.service;

/**
 * 补偿：Redis 库存归还 + 用户占位释放，用 tb_stock_log 的 (request_id, type) 唯一键保证只执行一次。
 * DB 库存的归还由调用方通过 CAS 语句完成。
 */
public interface CompensationService {

    boolean rollback(String requestId, long activityId, long userId, int qty, String reason);
}
