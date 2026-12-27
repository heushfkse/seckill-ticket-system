package com.seckill.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Redisson 仅承担「定时任务分布式互斥锁」这类能力，业务热路径全部走 StringRedisTemplate + Lua，
 * 避免两套客户端在连接与序列化上互相干扰。
 */
@Configuration
public class RedissonConfig {

    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient(@Value("${spring.data.redis.host:127.0.0.1}") String host,
                                         @Value("${spring.data.redis.port:6379}") int port,
                                         @Value("${spring.data.redis.password:}") String password,
                                         @Value("${spring.data.redis.database:0}") int database) {
        Config config = new Config();
        config.useSingleServer()
                .setAddress("redis://" + host + ":" + port)
                .setDatabase(database)
                .setConnectionMinimumIdleSize(2)
                .setConnectionPoolSize(8);
        if (password != null && !password.isBlank()) {
            config.useSingleServer().setPassword(password);
        }
        config.setThreads(4);
        config.setNettyThreads(4);
        return Redisson.create(config);
    }
}
