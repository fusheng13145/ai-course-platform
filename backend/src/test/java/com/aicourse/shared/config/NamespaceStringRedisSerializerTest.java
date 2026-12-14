package com.aicourse.shared.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 命名空间前缀：逻辑 key 透明加前缀，反序列化剥回，业务代码零改动。 */
class NamespaceStringRedisSerializerTest {

    @Test
    @DisplayName("序列化加前缀、反序列化剥前缀")
    void roundTrip_addsAndStripsPrefix() {
        NamespaceStringRedisSerializer serializer =
                new NamespaceStringRedisSerializer("aicourse-platform:");
        byte[] bytes = serializer.serialize("ratelimit:login:1");
        assertEquals("ratelimit:login:1", serializer.deserialize(bytes));
        // 模拟从 Redis 直接读回物理 key：反序列化后应还原成逻辑 key
        assertEquals("ratelimit:login:1",
                serializer.deserialize("aicourse-platform:ratelimit:login:1".getBytes()));
    }

    @Test
    @DisplayName("空前缀与 null 值安全")
    void nullAndEmptyPrefix_safe() {
        NamespaceStringRedisSerializer serializer = new NamespaceStringRedisSerializer("");
        assertNull(serializer.serialize(null));
        assertNull(serializer.deserialize(null));
        assertEquals("k", serializer.deserialize(serializer.serialize("k")));
    }
}
