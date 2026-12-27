package com.seckill.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.seckill.domain.entity.SeckillOrder;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

public interface SeckillOrderMapper extends BaseMapper<SeckillOrder> {

    /**
     * 状态 CAS：只有当前状态等于 from 才能更新，同时 state_version +1。
     */
    @Update("UPDATE tb_seckill_order SET state = #{to}, state_version = state_version + 1, "
            + "paid_at = CASE WHEN #{to} = 'PAID' THEN NOW() ELSE paid_at END, "
            + "closed_at = CASE WHEN #{to} IN ('TIMEOUT_CLOSED','CANCELLED') THEN NOW() ELSE closed_at END "
            + "WHERE id = #{id} AND state = #{from}")
    int casState(@Param("id") Long id, @Param("from") String from, @Param("to") String to);

    @Select("SELECT * FROM tb_seckill_order WHERE state = 'CREATED' AND expire_at < NOW() ORDER BY id LIMIT #{limit}")
    List<SeckillOrder> selectExpired(@Param("limit") int limit);

    @Select("SELECT COUNT(*) FROM tb_seckill_order WHERE activity_id = #{activityId} AND state IN ('CREATED','PAID')")
    long countValidByActivity(@Param("activityId") long activityId);

    @Select("SELECT * FROM tb_seckill_order WHERE user_id = #{userId} ORDER BY id DESC")
    List<SeckillOrder> selectByUser(@Param("userId") long userId);

    @Select("SELECT * FROM tb_seckill_order WHERE order_no = #{orderNo}")
    SeckillOrder selectByOrderNo(@Param("orderNo") String orderNo);

    @Select("SELECT * FROM tb_seckill_order WHERE user_id = #{userId} AND activity_id = #{activityId}")
    SeckillOrder selectByUserAndActivity(@Param("userId") long userId, @Param("activityId") long activityId);

    @Select("SELECT * FROM tb_seckill_order WHERE request_id = #{requestId}")
    SeckillOrder selectByRequestId(@Param("requestId") String requestId);
}
