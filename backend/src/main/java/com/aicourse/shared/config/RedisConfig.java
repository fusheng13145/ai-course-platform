package com.aicourse.shared.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.GenericJackson2JsonRedisSerializer;

import com.aicourse.shared.config.RedisObjectMapperFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Redis 序列化配置
 * 统一 Redis Key/Value 序列化规则，避免乱码、对象序列化异常
 */
@Configuration
public class RedisConfig {

    private static final Logger log = LoggerFactory.getLogger(RedisConfig.class);

    /**
     * 自定义 RedisTemplate（JSON 值序列化，用于缓存对象）。
     * @param factory Redis 连接工厂
     * @return RedisTemplate
     */
    @Bean
    @Primary
    public RedisTemplate<String, Object> redisTemplate(RedisConnectionFactory factory,
                                                      NamespaceProperties namespace) {
        RedisTemplate<String, Object> redisTemplate = new RedisTemplate<>();
        redisTemplate.setConnectionFactory(factory);

        // Key、HashKey 使用带项目前缀的字符串序列化：业务代码仍写逻辑 key，落库自动隔离。
        NamespaceStringRedisSerializer stringSerializer =
                new NamespaceStringRedisSerializer(namespace.getRedisPrefix());
        redisTemplate.setKeySerializer(stringSerializer);
        redisTemplate.setHashKeySerializer(stringSerializer);

        // Value、HashValue 使用 JSON 序列化，支持对象自动序列化
        // 使用带 JavaTimeModule 的 ObjectMapper，避免缓存实体（含 LocalDateTime 字段）序列化失败
        GenericJackson2JsonRedisSerializer jsonSerializer =
                new GenericJackson2JsonRedisSerializer(RedisObjectMapperFactory.create());
        redisTemplate.setValueSerializer(jsonSerializer);
        redisTemplate.setHashValueSerializer(jsonSerializer);

        // 初始化配置
        redisTemplate.afterPropertiesSet();
        log.info("[RedisConfig] 主 RedisTemplate（JSON 值序列化）初始化完成");
        return redisTemplate;
    }

    /**
     * 字符串专用 RedisTemplate（String 值序列化）。
     * 适用于限流、计数、会话黑名单等仅需存储字符串值的场景，避免 JSON 序列化开销。
     *
     * @param factory Redis 连接工厂
     * @return StringRedisTemplate
     */
    @Bean
    public StringRedisTemplate stringRedisTemplate(RedisConnectionFactory factory,
                                                   NamespaceProperties namespace) {
        StringRedisTemplate template = new StringRedisTemplate();
        template.setConnectionFactory(factory);
        NamespaceStringRedisSerializer stringSerializer =
                new NamespaceStringRedisSerializer(namespace.getRedisPrefix());
        template.setKeySerializer(stringSerializer);
        template.setHashKeySerializer(stringSerializer);
        template.afterPropertiesSet();
        log.info("[RedisConfig] StringRedisTemplate（字符串值序列化，前缀={}）初始化完成",
                namespace.getRedisPrefix());
        return template;
    }
}