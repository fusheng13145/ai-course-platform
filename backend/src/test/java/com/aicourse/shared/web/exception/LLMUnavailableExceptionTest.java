package com.aicourse.shared.web.exception;

import com.aicourse.shared.web.ApiCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LLMUnavailableExceptionTest {

    @Test
    @DisplayName("401/403 归为凭据被拒")
    void kindOfStatus_credentialRejected() {
        assertEquals(LLMUnavailableException.Kind.CREDENTIAL_REJECTED,
                LLMUnavailableException.kindOfStatus(401));
        assertEquals(LLMUnavailableException.Kind.CREDENTIAL_REJECTED,
                LLMUnavailableException.kindOfStatus(403));
    }

    @Test
    @DisplayName("402/429 归为额度或限流")
    void kindOfStatus_quotaOrThrottled() {
        assertEquals(LLMUnavailableException.Kind.QUOTA_OR_THROTTLED,
                LLMUnavailableException.kindOfStatus(402));
        assertEquals(LLMUnavailableException.Kind.QUOTA_OR_THROTTLED,
                LLMUnavailableException.kindOfStatus(429));
    }

    @Test
    @DisplayName("其他状态码归为上游不可达")
    void kindOfStatus_upstreamUnreachable() {
        assertEquals(LLMUnavailableException.Kind.UPSTREAM_UNREACHABLE,
                LLMUnavailableException.kindOfStatus(500));
        assertEquals(LLMUnavailableException.Kind.UPSTREAM_UNREACHABLE,
                LLMUnavailableException.kindOfStatus(200));
    }

    @Test
    @DisplayName("异常始终返回 503 并保留失败类别")
    void exceptionCarriesKindAndStatus() {
        RuntimeException cause = new RuntimeException("timeout");
        LLMUnavailableException e = new LLMUnavailableException(
                LLMUnavailableException.Kind.UPSTREAM_UNREACHABLE, "上游超时", cause);
        assertEquals(ApiCode.SERVICE_UNAVAILABLE, e.getCode());
        assertEquals("上游超时", e.getMessage());
        assertEquals(LLMUnavailableException.Kind.UPSTREAM_UNREACHABLE, e.kind());
        assertSame(cause, e.getCause());
    }
}
