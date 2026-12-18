package com.aicourse.ai.domain.llm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PromptRegistryTest {

    @Test
    @DisplayName("登记表中的核心场景返回语义版本")
    void coreKeysAreRegistered() {
        for (String key : new String[]{"rag", "qa_stream", "question", "chat", "content",
                "plagiarism", "recommend", "extract_graph", "analyze",
                "hint_l1", "hint_l2", "hint_l3"}) {
            assertTrue(PromptRegistry.isRegistered(key), "未登记 key=" + key);
            PromptRegistry.PromptVersion v = PromptRegistry.current(key);
            assertEquals(key, v.key());
            assertFalse(v.version().isBlank());
            assertFalse("unregistered".equals(v.version()));
        }
    }

    @Test
    @DisplayName("未登记 key 返回 unregistered，不抛异常")
    void unknownKeyIsUnregistered() {
        assertEquals("unregistered", PromptRegistry.current("not_registered_key").version());
        assertEquals("not_registered_key", PromptRegistry.current("not_registered_key").key());
        assertEquals("unknown", PromptRegistry.current(null).key());
        assertEquals("unregistered", PromptRegistry.current(" ").version());
    }
}