package com.seckill.common;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class IdGenerator {

    private static final char[] BASE = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".toCharArray();

    private IdGenerator() {
    }

    /**
     * 请求ID：时间前缀 + 随机后缀，既有趋势性又足够离散。
     */
    public static String requestId() {
        return "r" + System.currentTimeMillis() + rand(8);
    }

    /**
     * 订单号：业务前缀 + 时间 + 随机。
     */
    public static String orderNo() {
        return "O" + System.currentTimeMillis() + rand(6);
    }

    public static String uuid() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static String rand(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(BASE[ThreadLocalRandom.current().nextInt(BASE.length)]);
        }
        return sb.toString();
    }
}
