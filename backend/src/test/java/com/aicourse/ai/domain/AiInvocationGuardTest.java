package com.aicourse.ai.domain;

import com.aicourse.governance.domain.SysConfigComponent;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("AI 调用守卫：总开关 + 提问内容策略")
class AiInvocationGuardTest {

    @Mock
    private SysConfigComponent sysConfigComponent;

    private AiInvocationGuard guard;

    @BeforeEach
    void setUp() {
        guard = new AiInvocationGuard(sysConfigComponent);
    }

    @Test
    @DisplayName("缺省（配置行不存在）时总开关放行、内容策略不拦")
    void defaults_allowEverything() {
        when(sysConfigComponent.getConfig(AiInvocationGuard.SERVICE_ENABLED_KEY)).thenReturn(null);
        when(sysConfigComponent.getConfig(AiInvocationGuard.SAFETY_ENABLED_KEY)).thenReturn(null);
        when(sysConfigComponent.getConfig(AiInvocationGuard.BLOCKED_TERMS_KEY)).thenReturn(null);

        assertDoesNotThrow(() -> guard.assertQuestionAllowed("TCP 三次握手为什么是三次？"));
    }

    @Test
    @DisplayName("总开关显式 false：503，且先于内容策略判定")
    void serviceDisabled_returns503() {
        when(sysConfigComponent.getConfig(AiInvocationGuard.SERVICE_ENABLED_KEY)).thenReturn("false");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> guard.assertQuestionAllowed("任何问题"));
        assertEquals(ApiCode.SERVICE_UNAVAILABLE, ex.getCode());
    }

    @Test
    @DisplayName("内容策略关闭时即使命中词表也放行")
    void safetyDisabled_ignoresTerms() {
        when(sysConfigComponent.getConfig(AiInvocationGuard.SERVICE_ENABLED_KEY)).thenReturn("true");
        when(sysConfigComponent.getConfig(AiInvocationGuard.SAFETY_ENABLED_KEY)).thenReturn("false");

        assertDoesNotThrow(() -> guard.assertQuestionAllowed("包含某拦截词"));
    }

    @Test
    @DisplayName("命中词表：400，且提示不回显命中词")
    void blockedTerm_returns400WithoutEcho() {
        when(sysConfigComponent.getConfig(AiInvocationGuard.SERVICE_ENABLED_KEY)).thenReturn("true");
        when(sysConfigComponent.getConfig(AiInvocationGuard.SAFETY_ENABLED_KEY)).thenReturn("true");
        when(sysConfigComponent.getConfig(AiInvocationGuard.BLOCKED_TERMS_KEY)).thenReturn("代写，枪手\n作弊");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> guard.assertQuestionAllowed("能不能帮我找个枪手？"));
        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
        assertFalse(ex.getMessage().contains("枪手"), "提示不得回显命中词，避免反推词表");
    }

    @Test
    @DisplayName("大小写与全角半角归一后再匹配")
    void matchingIsCaseInsensitiveAndWidthInsensitive() {
        when(sysConfigComponent.getConfig(AiInvocationGuard.SERVICE_ENABLED_KEY)).thenReturn("true");
        when(sysConfigComponent.getConfig(AiInvocationGuard.SAFETY_ENABLED_KEY)).thenReturn("true");
        when(sysConfigComponent.getConfig(AiInvocationGuard.BLOCKED_TERMS_KEY)).thenReturn("ＥＸＡＭ　ＬＥＡＫ");

        assertThrows(BusinessException.class,
                () -> guard.assertQuestionAllowed("exam leak 在哪里"));
    }

    @Test
    @DisplayName("词表解析：中英文逗号/分号/换行、去空白、去重、小写")
    void parseTerms_normalizes() {
        List<String> terms = AiInvocationGuard.parseTerms(" Alpha，beta; GAMMA\n\nalpha ");
        assertEquals(List.of("alpha", "beta", "gamma"), terms);
        assertTrue(AiInvocationGuard.parseTerms(null).isEmpty());
        assertTrue(AiInvocationGuard.parseTerms("  , ， ; ").isEmpty());
    }

    @Test
    @DisplayName("空白提问不拦截，避免把空输入当违规")
    void blankQuestion_passes() {
        when(sysConfigComponent.getConfig(AiInvocationGuard.SERVICE_ENABLED_KEY)).thenReturn("true");

        assertDoesNotThrow(() -> guard.assertQuestionAllowed("   "));
        assertDoesNotThrow(() -> guard.assertQuestionAllowed(null));
    }
}