package com.seckill.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.seckill.domain.entity.Activity;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

public interface ActivityMapper extends BaseMapper<Activity> {

    /**
     * DB 侧库存 CAS 扣减，stock >= qty 才允许扣减，天然防止超卖。
     */
    @Update("UPDATE tb_activity SET stock = stock - #{qty}, version = version + 1, updated_at = NOW() "
            + "WHERE id = #{id} AND stock >= #{qty}")
    int deductStock(@Param("id") Long id, @Param("qty") int qty);

    /**
     * 归还库存，不允许超过初始库存。
     */
    @Update("UPDATE tb_activity SET stock = stock + #{qty}, version = version + 1, updated_at = NOW() "
            + "WHERE id = #{id} AND stock + #{qty} <= initial_stock")
    int restoreStock(@Param("id") Long id, @Param("qty") int qty);

    @Select("SELECT * FROM tb_activity ORDER BY id")
    List<Activity> selectAll();

    @Select("SELECT * FROM tb_activity WHERE end_time > NOW()")
    List<Activity> selectOngoing();
}
