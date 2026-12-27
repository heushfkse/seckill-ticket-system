package com.seckill.mq;

/**
 * 消息队列抽象：当前实现为 Redis Stream，替换 RocketMQ/Kafka 时只需换实现类，
 * 业务层只依赖此接口（send / sendToDlq）。
 */
public interface OrderMessagePublisher {

    void send(OrderMessage message);

    void sendToDlq(OrderMessage message, String reason);
}
