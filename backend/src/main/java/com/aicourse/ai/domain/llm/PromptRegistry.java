package com.aicourse.ai.domain.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStream;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 业务提示词版本登记表（X-06-1）。
 *
 * <p>登记表位于 {@code classpath:prompts/prompt-registry.json}，每个业务场景有稳定
 * {@code key} 与语义版本；调用日志记录命中的 key/version，使 prompt 变更可追溯、可回放。
 * 未登记的 key 返回 {@code unregistered}，不阻断调用，但应在接入新场景时补登记。</p>
 */
public final class PromptRegistry {

    private static final Logger log = LoggerFactory.getLogger(PromptRegistry.class);
    private static final String RESOURCE = "prompts/prompt-registry.json";
    private static final Map<String, Entry> ENTRIES = load();

    private PromptRegistry() {
    }

    /** 一次调用的提示词登记信息。 */
    public record PromptVersion(String key, String version) {
    }

    private record Entry(String key, String version, String source, String description) {
    }

    /** 查当前版本；未登记时返回 {@code unregistered}，绝不为 null。 */
    public static PromptVersion current(String key) {
        String normalized = normalizeKey(key);
        Entry entry = ENTRIES.get(normalized);
        return new PromptVersion(normalized, entry != null ? entry.version() : "unregistered");
    }

    /** 是否已登记该 key。 */
    public static boolean isRegistered(String key) {
        return ENTRIES.containsKey(normalizeKey(key));
    }

    /** 已登记条目（只读，按文件顺序）。 */
    public static Map<String, PromptVersion> all() {
        Map<String, PromptVersion> out = new LinkedHashMap<>();
        for (Entry e : ENTRIES.values()) {
            out.put(e.key(), new PromptVersion(e.key(), e.version()));
        }
        return Collections.unmodifiableMap(out);
    }

    private static String normalizeKey(String key) {
        if (key == null || key.isBlank()) {
            return "unknown";
        }
        return key.trim();
    }

    private static Map<String, Entry> load() {
        try (InputStream in = PromptRegistry.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                log.warn("提示词登记表 {} 不存在，所有调用将标记 unregistered", RESOURCE);
                return Map.of();
            }
            JsonNode root = new ObjectMapper().readTree(in);
            JsonNode prompts = root.path("prompts");
            Map<String, Entry> map = new LinkedHashMap<>();
            if (prompts.isArray()) {
                for (JsonNode p : prompts) {
                    String key = p.path("key").asText(null);
                    String version = p.path("version").asText(null);
                    if (key == null || key.isBlank() || version == null || version.isBlank()) {
                        log.warn("提示词登记条目缺少 key/version，已跳过: {}", p);
                        continue;
                    }
                    map.put(key, new Entry(key, version, p.path("source").asText(null),
                            p.path("description").asText(null)));
                }
            }
            return Collections.unmodifiableMap(map);
        } catch (Exception e) {
            log.error("加载提示词登记表 {} 失败，所有调用将标记 unregistered: {}", RESOURCE, e.getMessage());
            return Map.of();
        }
    }
}