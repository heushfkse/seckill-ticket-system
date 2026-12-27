package com.seckill.service;

import com.seckill.dto.ActivityStatVO;
import com.seckill.dto.ActivityVO;
import com.seckill.domain.entity.Activity;

import java.util.List;

public interface ActivityService {

    List<ActivityVO> list();

    ActivityVO detail(long activityId);

    /**
     * 场次信息走 Redis 缓存（TTL 秒级），回源 DB，避免每次请求打库。
     */
    Activity getCachedActivity(long activityId);

    ActivityStatVO stat(long activityId);
}
