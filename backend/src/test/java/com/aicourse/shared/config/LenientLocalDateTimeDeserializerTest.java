package com.aicourse.shared.config;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

class LenientLocalDateTimeDeserializerTest {

    private ObjectMapper mapper;

    @BeforeEach
    void setUp() {
        SimpleModule module = new SimpleModule();
        module.addDeserializer(LocalDateTime.class, new LenientLocalDateTimeDeserializer());
        mapper = new ObjectMapper().registerModule(module);
    }

    @Test
    @DisplayName("整数毫秒时间戳按 epoch 解析")
    void deserialize_epochMillis() throws Exception {
        long millis = 1_789_000_000_000L;
        LocalDateTime expected = LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault());
        assertEquals(expected, mapper.readValue(String.valueOf(millis), LocalDateTime.class));
    }

    @Test
    @DisplayName("ISO 与空格分隔两种文本格式均可解析")
    void deserialize_textFormats() throws Exception {
        assertEquals(LocalDateTime.of(2026, 12, 1, 10, 20),
                mapper.readValue("\"2026-12-01T10:20:00\"", LocalDateTime.class));
        assertEquals(LocalDateTime.of(2026, 12, 1, 10, 20),
                mapper.readValue("\"2026-12-01 10:20:00\"", LocalDateTime.class));
    }

    @Test
    @DisplayName("空串与空白返回 null")
    void deserialize_blankReturnsNull() throws Exception {
        assertNull(mapper.readValue("\"\"", LocalDateTime.class));
        assertNull(mapper.readValue("\"   \"", LocalDateTime.class));
        assertNull(mapper.readValue("null", LocalDateTime.class));
    }

    @Test
    @DisplayName("无法解析的文本抛出携带原始值的映射异常")
    void deserialize_invalidTextThrows() {
        JsonMappingException error = assertThrows(JsonMappingException.class,
                () -> mapper.readValue("\"not-a-date\"", LocalDateTime.class));
        assertTrue(error instanceof com.fasterxml.jackson.databind.exc.InvalidFormatException
                || error.getCause() instanceof com.fasterxml.jackson.databind.exc.InvalidFormatException);
        assertTrue(error.getMessage().contains("not-a-date"));
    }
}
