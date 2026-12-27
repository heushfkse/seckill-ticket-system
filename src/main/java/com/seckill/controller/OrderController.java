package com.seckill.controller;

import com.seckill.common.Result;
import com.seckill.domain.entity.SeckillOrder;
import com.seckill.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @PostMapping("/{orderNo}/pay")
    public Result<SeckillOrder> pay(@PathVariable String orderNo) {
        return Result.ok(orderService.pay(orderNo));
    }

    @PostMapping("/{orderNo}/cancel")
    public Result<SeckillOrder> cancel(@PathVariable String orderNo) {
        return Result.ok(orderService.cancel(orderNo));
    }

    @GetMapping
    public Result<List<SeckillOrder>> list(@RequestParam long userId) {
        return Result.ok(orderService.listByUser(userId));
    }

    @GetMapping("/{orderNo}")
    public Result<SeckillOrder> detail(@PathVariable String orderNo) {
        return Result.ok(orderService.get(orderNo));
    }
}
