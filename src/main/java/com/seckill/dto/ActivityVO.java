package com.seckill.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record ActivityVO(Long id,
                         String name,
                         BigDecimal price,
                         int stock,
                         int initialStock,
                         Integer redisStock,
                         LocalDateTime startTime,
                         LocalDateTime endTime,
                         boolean inWindow,
                         boolean selling) {
}
