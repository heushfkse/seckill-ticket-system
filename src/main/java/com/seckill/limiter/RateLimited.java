package com.seckill.limiter;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 滑动窗口限流注解，维度可选用户或 IP。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface RateLimited {

    /** 窗口内允许的请求数 */
    int limit() default -1;

    /** 窗口长度（毫秒） */
    long windowMs() default -1;

    RateLimitDimension dimension() default RateLimitDimension.USER;
}
