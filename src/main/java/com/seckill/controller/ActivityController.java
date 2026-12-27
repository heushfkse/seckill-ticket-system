package com.seckill.controller;

import com.seckill.common.Result;
import com.seckill.dto.ActivityStatVO;
import com.seckill.dto.ActivityVO;
import com.seckill.service.ActivityService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/activities")
@RequiredArgsConstructor
public class ActivityController {

    private final ActivityService activityService;

    @GetMapping
    public Result<List<ActivityVO>> list() {
        return Result.ok(activityService.list());
    }

    @GetMapping("/{id}")
    public Result<ActivityVO> detail(@PathVariable long id) {
        return Result.ok(activityService.detail(id));
    }

    @GetMapping("/{id}/stat")
    public Result<ActivityStatVO> stat(@PathVariable long id) {
        return Result.ok(activityService.stat(id));
    }
}
