package com.seckill.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("tb_seckill_order")
public class SeckillOrder {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String orderNo;

    private String requestId;

    private Long userId;

    private Long activityId;

    private BigDecimal amount;

    /** OrderState 名称 */
    private String state;

    private Integer stateVersion;

    private LocalDateTime createdAt;

    private LocalDateTime paidAt;

    private LocalDateTime closedAt;

    private LocalDateTime expireAt;
}
