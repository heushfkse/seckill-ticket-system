package com.seckill.common;

/**
 * 业务返回码：code=0 表示成功，其余为业务错误码。
 */
public enum ResultCode {

    SUCCESS(0, "成功"),
    INVALID_PARAM(400, "参数错误"),
    NOT_FOUND(404, "资源不存在"),
    SOLD_OUT(409, "库存不足"),
    EXPIRED(410, "活动或订单已过期"),
    RATE_LIMITED(429, "请求过于频繁"),
    DUPLICATE_REQUEST(460, "重复请求"),
    ILLEGAL_STATE(461, "非法的状态流转"),
    SYSTEM_ERROR(500, "系统繁忙，请稍后重试");

    private final int code;
    private final String message;

    ResultCode(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }
}
