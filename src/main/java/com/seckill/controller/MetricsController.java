package com.seckill.controller;

import com.seckill.common.Result;
import com.seckill.metrics.SeckillMetrics;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/metrics")
@RequiredArgsConstructor
public class MetricsController {

    private final SeckillMetrics seckillMetrics;

    @GetMapping("/summary")
    public Result<Map<String, Object>> summary() {
        return Result.ok(seckillMetrics.summary());
    }
}
