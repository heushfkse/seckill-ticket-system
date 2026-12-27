package com.seckill.limiter;

import com.seckill.common.BizException;
import com.seckill.common.RedisKeys;
import com.seckill.common.ResultCode;
import com.seckill.metrics.SeckillMetrics;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;
import java.util.Arrays;

@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "seckill.limiter.enabled", havingValue = "true", matchIfMissing = true)
public class RateLimitAspect {

    private final SlidingWindowRateLimiter limiter;
    private final SeckillMetrics metrics;

    @Value("${seckill.limiter.default-limit:50}")
    private int defaultLimit;

    @Value("${seckill.limiter.default-window-ms:1000}")
    private long defaultWindowMs;

    @Around("@annotation(rateLimited)")
    public Object around(ProceedingJoinPoint pjp, RateLimited rateLimited) throws Throwable {
        int limit = rateLimited.limit() > 0 ? rateLimited.limit() : defaultLimit;
        long window = rateLimited.windowMs() > 0 ? rateLimited.windowMs() : defaultWindowMs;

        String scope = resolveScope(pjp.getArgs(), rateLimited.dimension());
        String key = RedisKeys.rateLimit(rateLimited.dimension().name().toLowerCase(),
                scope, pjp.getSignature().toShortString());

        if (!limiter.tryAcquire(key, limit, window)) {
            metrics.rateLimited();
            log.warn("限流拒绝 scope={} key={} limit={} windowMs={}", scope, key, limit, window);
            throw new BizException(ResultCode.RATE_LIMITED, "请求过于频繁，请稍后再试");
        }
        return pjp.proceed();
    }

    private String resolveScope(Object[] args, RateLimitDimension dimension) {
        HttpServletRequest request = currentRequest();
        if (dimension == RateLimitDimension.IP) {
            return request == null ? "unknown" : clientIp(request);
        }
        String userId = userIdFromArgs(args);
        if (userId == null && request != null) {
            userId = request.getParameter("userId");
            if (userId == null) {
                userId = request.getHeader("X-User-Id");
            }
        }
        if (userId != null) {
            return userId;
        }
        return request == null ? "unknown" : clientIp(request);
    }

    /**
     * 从已绑定的请求体对象里取 userId，避免为了限流再读一次请求流。
     */
    private String userIdFromArgs(Object[] args) {
        return Arrays.stream(args)
                .filter(arg -> arg != null && !(arg instanceof CharSequence) && !(arg instanceof Number))
                .map(this::invokeGetUserId)
                .filter(v -> v != null)
                .map(String::valueOf)
                .findFirst()
                .orElse(null);
    }

    private Object invokeGetUserId(Object arg) {
        try {
            Method method = arg.getClass().getMethod("getUserId");
            return method.invoke(arg);
        } catch (Exception ignored) {
            return null;
        }
    }

    private HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            return attrs.getRequest();
        }
        return null;
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
