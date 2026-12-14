package com.aicourse.ai.domain.llm;

import com.aicourse.ai.infrastructure.llm.*;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.ai.model.AiAssistant;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.ai.domain.AiAssistantSecretCodec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

/**
 * 助手专用供应商工厂单元测试。
 *
 * <p>这里是 SSRF 的唯一收敛点：自定义 Base URL 只放行供应商官方域名（Ollama 只放行本机回环）。
 * 该实现此前零覆盖（58 个分支全缺），因此把「放行」与「拒绝」两侧都写成用例：
 * 只测拒绝侧会漏掉默认域名/默认模型/默认 Key 的回填分支，只测放行侧则等于没守边界。</p>
 */
@ExtendWith(MockitoExtension.class)
class AiAssistantProviderFactoryTest {

    @Mock private AiAssistantSecretCodec secretCodec;

    private AiAssistantProviderFactory factory;

    @BeforeEach
    void setUp() {
        factory = new AiAssistantProviderFactory(secretCodec);
        ReflectionTestUtils.setField(factory, "deepseekKey", "sk-deepseek");
        ReflectionTestUtils.setField(factory, "deepseekBase", "https://api.deepseek.com/v1");
        ReflectionTestUtils.setField(factory, "deepseekModel", "deepseek-chat");
        ReflectionTestUtils.setField(factory, "openaiKey", "sk-openai");
        ReflectionTestUtils.setField(factory, "openaiBase", "https://api.openai.com/v1");
        ReflectionTestUtils.setField(factory, "openaiModel", "gpt-4o-mini");
        ReflectionTestUtils.setField(factory, "qwenKey", "sk-qwen");
        ReflectionTestUtils.setField(factory, "qwenBase", "https://dashscope.aliyuncs.com/compatible-mode/v1");
        ReflectionTestUtils.setField(factory, "qwenModel", "qwen-plus");
        ReflectionTestUtils.setField(factory, "ollamaBase", "http://localhost:11434");
        ReflectionTestUtils.setField(factory, "ollamaModel", "qwen2.5:7b-instruct");
        ReflectionTestUtils.setField(factory, "connectTimeout", 5);
        ReflectionTestUtils.setField(factory, "readTimeout", 60);
        ReflectionTestUtils.setField(factory, "maxRetries", 2);
    }

    private AiAssistant assistant(String provider) {
        AiAssistant a = new AiAssistant();
        a.setId(7L);
        a.setApiProvider(provider);
        return a;
    }

    private void assertBadRequest(Runnable action) {
        BusinessException e = assertThrows(BusinessException.class, action::run);
        assertEquals(ApiCode.BAD_REQUEST, e.getCode());
    }

    // ---------- create ----------

    @Test
    @DisplayName("create - 助手为空或继承全局路由时返回 null（调用方据此走全局供应商）")
    void create_inherit() {
        assertNull(factory.create(null));
        assertNull(factory.create(assistant(null)));
        assertNull(factory.create(assistant("  INHERIT  ")));
        assertNull(factory.create(assistant("   ")));
    }

    @Test
    @DisplayName("create - deepseek 用默认域名/模型/Key，模型名带助手维度前缀便于计量")
    void create_deepseekDefaults() {
        LLMProvider provider = factory.create(assistant("DeepSeek"));
        assertInstanceOf(OpenAiCompatibleProvider.class, provider);
        assertTrue(provider.name().startsWith("assistant+"));
        assertTrue(provider.name().contains("7"));
    }

    @Test
    @DisplayName("create - 自定义 Base URL 通过域名白名单（尾部斜杠不误判）")
    void create_customBase() {
        AiAssistant a = assistant("deepseek");
        a.setApiBaseUrl("https://api.deepseek.com/v1///");
        assertNotNull(factory.create(a), "官方域名 + 多个尾部斜杠应被接受");

        AiAssistant foreign = assistant("deepseek");
        foreign.setApiBaseUrl("https://evil.example.com/v1");
        assertBadRequest(() -> factory.create(foreign));
    }

    @Test
    @DisplayName("create - 自定义模型与密文 Key 优先于默认值")
    void create_customModelAndKey() {
        AiAssistant a = assistant("deepseek");
        a.setApiModel("  deepseek-reasoner ");
        a.setApiKeyCipher("cipher");
        a.setMaxTokens(512);
        when(secretCodec.decrypt("cipher")).thenReturn("sk-from-cipher");

        LLMProvider provider = factory.create(a);
        assertEquals("deepseek-reasoner", ReflectionTestUtils.getField(provider, "model"));
        assertEquals(512, ReflectionTestUtils.getField(provider, "maxTokens"));
        assertEquals("sk-from-cipher", ReflectionTestUtils.getField(provider, "apiKey"));
    }

    @Test
    @DisplayName("create - 密文解不出时 503，不把空 Key 发出去")
    void create_decryptFailure() {
        AiAssistant a = assistant("openai");
        a.setApiKeyCipher("broken");
        when(secretCodec.decrypt("broken")).thenThrow(new IllegalStateException("bad cipher"));

        BusinessException e = assertThrows(BusinessException.class, () -> factory.create(a));
        assertEquals(ApiCode.SERVICE_UNAVAILABLE, e.getCode());
    }

    @Test
    @DisplayName("create - ollama 走本机实现，用本机默认域名与模型")
    void create_ollama() {
        AiAssistant a = assistant("ollama");
        LLMProvider provider = factory.create(a);
        assertInstanceOf(OllamaProvider.class, provider);
        assertEquals("http://localhost:11434", ReflectionTestUtils.getField(provider, "baseUrl"));
        assertEquals("qwen2.5:7b-instruct", ReflectionTestUtils.getField(provider, "model"));
    }

    @Test
    @DisplayName("create - 未知供应商在解析默认域名时 400")
    void create_unknownProvider() {
        assertBadRequest(() -> factory.create(assistant("gemini")));
    }

    // ---------- validateBaseUrl ----------

    @Test
    @DisplayName("validateBaseUrl - 空地址或继承全局路由时不校验")
    void validate_skipsEmpty() {
        assertDoesNotThrow(() -> factory.validateBaseUrl("deepseek", null));
        assertDoesNotThrow(() -> factory.validateBaseUrl("deepseek", "   "));
        assertDoesNotThrow(() -> factory.validateBaseUrl("inherit", "https://evil.example.com"));
        assertDoesNotThrow(() -> factory.validateBaseUrl("gemini", null));
    }

    @Test
    @DisplayName("validateBaseUrl - 各官方 https 域名放行")
    void validate_allowedHosts() {
        assertDoesNotThrow(() -> factory.validateBaseUrl("deepseek", "https://api.deepseek.com/v1"));
        assertDoesNotThrow(() -> factory.validateBaseUrl("deepseek", "https://API.DeepSeek.com/v1"));
        assertDoesNotThrow(() -> factory.validateBaseUrl("openai", "https://api.openai.com/v1"));
        assertDoesNotThrow(() -> factory.validateBaseUrl("qwen", "https://dashscope.aliyuncs.com/compatible-mode/v1"));
    }

    @Test
    @DisplayName("validateBaseUrl - 非官方域名/非 https 一律 400（SSRF 边界）")
    void validate_rejectsForeignHost() {
        assertBadRequest(() -> factory.validateBaseUrl("deepseek", "https://evil.example.com/v1"));
        assertBadRequest(() -> factory.validateBaseUrl("deepseek", "http://api.deepseek.com/v1"));
        assertBadRequest(() -> factory.validateBaseUrl("openai", "https://api.deepseek.com/v1"));
        assertBadRequest(() -> factory.validateBaseUrl("qwen", "https://api.deepseek.com/v1"));
    }

    @Test
    @DisplayName("validateBaseUrl - 无法解析的地址与未知供应商 400")
    void validate_rejectsGarbage() {
        assertBadRequest(() -> factory.validateBaseUrl("deepseek", "https://api .deepseek.com"));
        assertBadRequest(() -> factory.validateBaseUrl("gemini", "https://api.gemini.example.com"));
    }

    @Test
    @DisplayName("validateBaseUrl - Ollama 只允许 http + 本机回环")
    void validate_ollamaLoopbackOnly() {
        assertDoesNotThrow(() -> factory.validateBaseUrl("ollama", "http://localhost:11434"));
        assertDoesNotThrow(() -> factory.validateBaseUrl("ollama", "http://127.0.0.1:11434"));
        assertDoesNotThrow(() -> factory.validateBaseUrl("ollama", "http://[::1]:11434"));
        assertBadRequest(() -> factory.validateBaseUrl("ollama", "https://localhost:11434"));
        assertBadRequest(() -> factory.validateBaseUrl("ollama", "http://10.0.0.8:11434"));
        assertBadRequest(() -> factory.validateBaseUrl("ollama", "http://localhost.evil.com:11434"));
    }
}
