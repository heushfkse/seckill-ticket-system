package com.seckill.service;

import com.seckill.domain.entity.SeckillOrder;

import java.util.List;

public interface OrderService {

    SeckillOrder pay(String orderNo);

    SeckillOrder cancel(String orderNo);

    SeckillOrder get(String orderNo);

    List<SeckillOrder> listByUser(long userId);

    /**
     * 超时关单：CAS 改状态 + 归还 DB 库存 + 补偿 Redis（stock_log 唯一键幂等）。
     *
     * @return true 表示本次真正完成了关单
     */
    boolean closeExpired(SeckillOrder order);
}
