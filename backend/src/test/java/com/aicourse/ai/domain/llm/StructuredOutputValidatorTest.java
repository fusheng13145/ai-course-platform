package com.aicourse.ai.domain.llm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StructuredOutputValidatorTest {

    @Test
    @DisplayName("剥离 ```json 围栏后解析为合法 JSON")
    void stripsJsonFence() {
        StructuredOutputValidator.Result r = StructuredOutputValidator.validate(
                "```json\n{\"a\":1}\n```", "{\"a\":1}");
        assertTrue(r.valid());
        assertEquals("{\"a\":1}", r.normalized());
    }

    @Test
    @DisplayName("非 JSON 输出校验失败并说明原因")
    void rejectsNonJson() {
        StructuredOutputValidator.Result r = StructuredOutputValidator.validate("模型解释而不是 JSON", null);
        assertFalse(r.valid());
        assertTrue(r.error().contains("不是合法 JSON"));
    }

    @Test
    @DisplayName("标准 JSON Schema：缺少必填字段与类型不符均失败，合法输出通过")
    void validatesStandardJsonSchema() {
        String schema = "{\"type\":\"object\",\"required\":[\"score\",\"level\"],"
                + "\"properties\":{\"score\":{\"type\":\"integer\"},"
                + "\"level\":{\"type\":\"string\",\"enum\":[\"易\",\"中\",\"难\"]}}}";
        assertTrue(StructuredOutputValidator.validate("{\"score\":8,\"level\":\"中\"}", schema).valid());
        assertTrue(StructuredOutputValidator.validate("{\"level\":\"中\"}", schema).error().contains("score"));
        assertTrue(StructuredOutputValidator.validate("{\"score\":\"8\",\"level\":\"中\"}", schema)
                .error().contains("integer"));
        assertTrue(StructuredOutputValidator.validate("{\"score\":8,\"level\":\"超难\"}", schema)
                .error().contains("enum"));
    }

    @Test
    @DisplayName("非 JSON Schema 的示例 schema 只做合法 JSON 校验，不误判")
    void nonJsonSchemaOnlyChecksJsonValidity() {
        StructuredOutputValidator.Result r = StructuredOutputValidator.validate(
                "{\"questions\":[{\"stem\":\"x\"}]}", "{\"questions\":[{\"stem\":\"示例\"}]}");
        assertTrue(r.valid());
    }
}