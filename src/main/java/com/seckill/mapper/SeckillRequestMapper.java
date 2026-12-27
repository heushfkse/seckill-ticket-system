package com.seckill.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.seckill.domain.entity.SeckillRequest;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

public interface SeckillRequestMapper extends BaseMapper<SeckillRequest> {

    @Update("UPDATE tb_seckill_request SET status = #{status}, order_no = #{orderNo}, message = #{message}, "
            + "updated_at = NOW() WHERE request_id = #{requestId}")
    int updateStatus(@Param("requestId") String requestId,
                     @Param("status") String status,
                     @Param("orderNo") String orderNo,
                     @Param("message") String message);

    @Select("SELECT COUNT(*) FROM tb_seckill_request WHERE activity_id = #{activityId} AND status = 'PROCESSING'")
    long countProcessing(@Param("activityId") long activityId);

    @Select("SELECT * FROM tb_seckill_request WHERE user_id = #{userId} AND activity_id = #{activityId} "
            + "ORDER BY created_at DESC LIMIT 1")
    SeckillRequest selectLatestByUser(@Param("userId") long userId, @Param("activityId") long activityId);
}
