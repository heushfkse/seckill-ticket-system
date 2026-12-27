package com.seckill.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("tb_stock_log")
public class StockLog {

    public static final String TYPE_RESERVE = "RESERVE";
    public static final String TYPE_ROLLBACK = "ROLLBACK";
    public static final String TYPE_ORDER = "ORDER";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long activityId;

    private String requestId;

    private Long userId;

    private String type;

    private Integer qty;

    private LocalDateTime createdAt;
}
