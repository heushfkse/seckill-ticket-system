package com.seckill.common;

import lombok.Data;
import org.slf4j.MDC;

/**
 * 统一返回结构 {code, message, data, traceId}。
 */
@Data
public class Result<T> {

    private int code;
    private String message;
    private T data;
    private String traceId;

    public static <T> Result<T> ok(T data) {
        return build(ResultCode.SUCCESS.getCode(), ResultCode.SUCCESS.getMessage(), data);
    }

    public static <T> Result<T> ok(String message, T data) {
        return build(ResultCode.SUCCESS.getCode(), message, data);
    }

    public static <T> Result<T> fail(ResultCode code, String message) {
        return build(code.getCode(), message == null ? code.getMessage() : message, null);
    }

    public static <T> Result<T> build(int code, String message, T data) {
        Result<T> r = new Result<>();
        r.setCode(code);
        r.setMessage(message);
        r.setData(data);
        r.setTraceId(MDC.get(TraceIdFilter.TRACE_ID));
        return r;
    }
}
