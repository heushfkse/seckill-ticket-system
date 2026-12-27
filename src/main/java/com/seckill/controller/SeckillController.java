package com.seckill.controller;

import com.seckill.common.Result;
import com.seckill.dto.SeckillCommand;
import com.seckill.dto.SeckillResultVO;
import com.seckill.limiter.RateLimitDimension;
import com.seckill.limiter.RateLimited;
import com.seckill.service.SeckillService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/seckill")
@RequiredArgsConstructor
public class SeckillController {

    private final SeckillService seckillService;

    @PostMapping
    @RateLimited(limit = 50, windowMs = 1000, dimension = RateLimitDimension.USER)
    public Result<SeckillResultVO> seckill(@Valid @RequestBody SeckillCommand command,
                                           @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return Result.ok(seckillService.seckill(command, idempotencyKey));
    }

    @GetMapping("/result/{requestId}")
    public Result<SeckillResultVO> result(@PathVariable String requestId) {
        return Result.ok(seckillService.result(requestId));
    }
}
