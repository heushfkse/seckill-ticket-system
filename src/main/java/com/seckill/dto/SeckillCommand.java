package com.seckill.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class SeckillCommand {

    @NotNull(message = "不能为空")
    private Long activityId;

    @NotNull(message = "不能为空")
    private Long userId;

    /**
     * 单场次订单以 uk_user_activity 兜底，因此当前仅支持单张购买。
     */
    @Min(value = 1, message = "至少为 1")
    @Max(value = 1, message = "当前仅支持单张购买")
    private Integer quantity = 1;
}
