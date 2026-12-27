package com.seckill.service;

import com.seckill.dto.SeckillCommand;
import com.seckill.dto.SeckillResultVO;

public interface SeckillService {

    SeckillResultVO seckill(SeckillCommand command, String idempotencyKey);

    SeckillResultVO result(String requestId);
}
