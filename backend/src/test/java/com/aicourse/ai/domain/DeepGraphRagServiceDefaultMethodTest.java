package com.aicourse.ai.domain;

import com.aicourse.ai.infrastructure.deepgraph.DeepGraphRagContract.DeepGraphRetrievalResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Answers.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 接口默认方法的兼容语义：不支持文档白名单的实现收到四参调用时，
 * 必须退回三参历史行为，而不是报错或静默返回 null。
 */
class DeepGraphRagServiceDefaultMethodTest {

    @Test
    void whitelistOverload_defaultsToLegacyRetrieval() {
        DeepGraphRagService service = mock(DeepGraphRagService.class, CALLS_REAL_METHODS);
        DeepGraphRetrievalResult expected =
                new DeepGraphRetrievalResult(List.of(), null, "ENGINE", null, null);
        when(service.retrieveTyped("q", 1L, 5)).thenReturn(expected);

        DeepGraphRetrievalResult actual =
                service.retrieveTyped("q", 1L, 5, Set.of("[资源] A班讲义.pdf"));

        assertSame(expected, actual);
        verify(service).retrieveTyped("q", 1L, 5);
    }
}
