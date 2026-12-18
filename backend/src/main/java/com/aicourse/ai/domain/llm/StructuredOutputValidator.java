package com.aicourse.ai.domain.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Iterator;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 结构化输出最小校验：剥离代码围栏、解析 JSON；当 schema 为 JSON Schema 形态时校验 type/required/properties/enum。 */
public final class StructuredOutputValidator {

    private static final Logger log = LoggerFactory.getLogger(StructuredOutputValidator.class);
    private static final ObjectMapper OM = new ObjectMapper();
    private static final Pattern FENCE = Pattern.compile("^```(?:json)?\\s*([\\s\\S]*?)\\s*```$", Pattern.CASE_INSENSITIVE);

    private StructuredOutputValidator() {
    }

    public record Result(boolean valid, String normalized, String error) {
        public static Result ok(String normalized) {
            return new Result(true, normalized, null);
        }

        public static Result fail(String error) {
            return new Result(false, null, error);
        }
    }

    public static Result validate(String rawOutput, String schema) {
        if (rawOutput == null || rawOutput.isBlank()) {
            return Result.fail("输出为空");
        }
        String normalized = unwrapFence(rawOutput.trim());
        JsonNode output;
        try {
            output = OM.readTree(normalized);
        } catch (Exception e) {
            log.debug("结构化输出不是合法 JSON，交由调用方重试/失败处理: {}", e.getMessage());
            return Result.fail("不是合法 JSON：" + e.getMessage());
        }
        if (output == null || output.isMissingNode() || output.isNull()) {
            return Result.fail("JSON 内容为空");
        }
        if (schema != null && !schema.isBlank()) {
            JsonNode schemaNode;
            try {
                schemaNode = OM.readTree(schema);
            } catch (Exception e) {
                log.debug("调用方 schema 不是合法 JSON，跳过 schema 校验，仅保留 JSON 合法性校验: {}", e.getMessage());
                schemaNode = null;
            }
            if (schemaNode != null && isJsonSchemaShape(schemaNode)) {
                String error = validateNode(output, schemaNode, "$");
                if (error != null) {
                    return Result.fail(error);
                }
            }
        }
        return Result.ok(normalized);
    }

    private static String unwrapFence(String text) {
        Matcher matcher = FENCE.matcher(text);
        return matcher.matches() ? matcher.group(1).trim() : text;
    }

    private static boolean isJsonSchemaShape(JsonNode node) {
        if (node == null || !node.isObject()) {
            return false;
        }
        return node.has("type") || node.has("required") || node.has("properties")
                || node.has("items") || node.has("$schema");
    }

    private static String validateNode(JsonNode value, JsonNode schema, String path) {
        if (schema.has("enum") && schema.get("enum").isArray()) {
            boolean matched = false;
            for (JsonNode option : schema.get("enum")) {
                if (option.equals(value)) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                return path + " 不在 enum 允许值内";
            }
        }
        if (schema.has("type")) {
            String type = schema.get("type").asText();
            boolean ok = switch (type) {
                case "object" -> value.isObject();
                case "array" -> value.isArray();
                case "string" -> value.isTextual();
                case "number" -> value.isNumber();
                case "integer" -> value.isIntegralNumber();
                case "boolean" -> value.isBoolean();
                case "null" -> value.isNull();
                default -> true;
            };
            if (!ok) {
                return path + " 类型应为 " + type;
            }
        }
        if (value.isObject()) {
            JsonNode required = schema.get("required");
            if (required != null && required.isArray()) {
                for (JsonNode name : required) {
                    if (!value.has(name.asText())) {
                        return path + " 缺少必填字段 " + name.asText();
                    }
                }
            }
            JsonNode properties = schema.get("properties");
            if (properties != null && properties.isObject()) {
                for (Iterator<Map.Entry<String, JsonNode>> it = properties.fields(); it.hasNext(); ) {
                    Map.Entry<String, JsonNode> entry = it.next();
                    if (value.has(entry.getKey())) {
                        String error = validateNode(value.get(entry.getKey()), entry.getValue(),
                                path + "." + entry.getKey());
                        if (error != null) {
                            return error;
                        }
                    }
                }
            }
        }
        if (value.isArray() && schema.has("items") && schema.get("items").isObject()) {
            int index = 0;
            for (JsonNode item : value) {
                String error = validateNode(item, schema.get("items"), path + "[" + index + "]");
                if (error != null) {
                    return error;
                }
                index++;
            }
        }
        return null;
    }
}