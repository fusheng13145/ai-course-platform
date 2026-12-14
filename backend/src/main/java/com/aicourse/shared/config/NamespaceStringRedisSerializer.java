package com.aicourse.shared.config;

import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.data.redis.serializer.StringRedisSerializer;

/**
 * 给所有 Redis key 透明加项目前缀的序列化器。
 *
 * <p>挂在 RedisTemplate 的 key/hashKey 序列化器上，限流、配额、会话、缓存等既有代码
 * 继续按原 key 读写，落到 Redis 时自动变成 {@code <namespace>:<key>}。
 * 反序列化时剥掉前缀，读路径不需要感知命名空间。</p>
 */
public class NamespaceStringRedisSerializer implements RedisSerializer<String> {

    private final StringRedisSerializer delegate = new StringRedisSerializer();
    private final String prefix;

    public NamespaceStringRedisSerializer(String prefix) {
        this.prefix = prefix == null ? "" : prefix;
    }

    @Override
    public byte[] serialize(String value) throws SerializationException {
        if (value == null) {
            return null;
        }
        return delegate.serialize(prefix + value);
    }

    @Override
    public String deserialize(byte[] bytes) throws SerializationException {
        String value = delegate.deserialize(bytes);
        if (value == null) {
            return null;
        }
        return value.startsWith(prefix) ? value.substring(prefix.length()) : value;
    }

    /** 供运维排查：真实落库 key 的形状。 */
    public String physicalKey(String logicalKey) {
        return prefix + logicalKey;
    }

    public String prefix() {
        return prefix;
    }
}
