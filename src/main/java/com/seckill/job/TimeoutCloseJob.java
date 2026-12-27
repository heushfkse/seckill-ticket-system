package com.seckill.job;

import com.seckill.domain.entity.SeckillOrder;
import com.seckill.mapper.SeckillOrderMapper;
import com.seckill.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 超时未支付关单：每轮最多处理 200 笔，CAS 保证同一订单只会被关闭一次。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TimeoutCloseJob {

    private final SeckillOrderMapper orderMapper;
    private final OrderService orderService;

    @Value("${seckill.job.timeout-close-batch:200}")
    private int batchSize;

    public int run() {
        List<SeckillOrder> expired = orderMapper.selectExpired(batchSize);
        int closed = 0;
        for (SeckillOrder order : expired) {
            if (orderService.closeExpired(order)) {
                closed++;
            }
        }
        if (closed > 0) {
            log.info("超时关单完成，本轮关闭 {} 笔（扫描 {} 笔）", closed, expired.size());
        }
        return closed;
    }
}
