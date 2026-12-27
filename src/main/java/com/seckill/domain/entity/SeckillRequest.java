package com.seckill.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("tb_seckill_request")
public class SeckillRequest {

    @TableId(value = "request_id", type = IdType.INPUT)
    private String requestId;

    private Long userId;

    private Long activityId;

    /** SeckillStatus 名称 */
    private String status;

    private String orderNo;

    private String message;

    private Integer quantity;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
