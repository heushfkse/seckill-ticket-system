package com.seckill.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("tb_activity")
public class Activity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private BigDecimal price;

    private Integer stock;

    private Integer initialStock;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    private Integer version;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public boolean inWindow(LocalDateTime now) {
        return startTime != null && endTime != null
                && !now.isBefore(startTime) && !now.isAfter(endTime);
    }
}
