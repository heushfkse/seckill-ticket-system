package com.seckill.common;

import lombok.Getter;

/**
 * 业务异常，httpStatus 决定 HTTP 状态码（限流返回 429，其余业务错误仍然 200，便于前端统一处理）。
 */
@Getter
public class BizException extends RuntimeException {

    private final ResultCode resultCode;
    private final int httpStatus;

    public BizException(ResultCode resultCode, String message) {
        super(message == null ? resultCode.getMessage() : message);
        this.resultCode = resultCode;
        this.httpStatus = resultCode == ResultCode.RATE_LIMITED ? 429 : 200;
    }

    public BizException(ResultCode resultCode) {
        this(resultCode, resultCode.getMessage());
    }
}
