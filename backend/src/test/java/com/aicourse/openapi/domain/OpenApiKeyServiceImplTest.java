package com.aicourse.openapi.domain;

import com.aicourse.openapi.infrastructure.OpenApiKeyMapper;
import com.aicourse.openapi.model.IssuedApiKey;
import com.aicourse.openapi.model.OpenApiKey;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OpenApiKeyServiceImplTest {

    private OpenApiKeyMapper mapper;
    private OpenApiKeyServiceImpl service;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), OpenApiKey.class);
        mapper = mock(OpenApiKeyMapper.class);
        service = new OpenApiKeyServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        when(mapper.insert(any(OpenApiKey.class))).thenReturn(1);
        when(mapper.updateById(any(OpenApiKey.class))).thenReturn(1);
    }

    @Test
    void issue_storesHashOnly_andReturnsPlainOnce() {
        IssuedApiKey issued = service.issue("教务集成", 7L, 30);
        assertTrue(issued.apiKey().startsWith("yc_live_"));
        ArgumentCaptor<OpenApiKey> captor = ArgumentCaptor.forClass(OpenApiKey.class);
        verify(mapper).insert(captor.capture());
        OpenApiKey saved = captor.getValue();
        assertEquals(OpenApiKeyServiceImpl.sha256Hex(issued.apiKey()), saved.getKeyHash());
        assertNotEquals(issued.apiKey(), saved.getKeyHash());
        assertEquals(1L, saved.getTenantId());
        assertEquals("read", saved.getScopes());
        assertNotNull(saved.getExpiresAt());
    }

    @Test
    void issue_rejectsInvalidInput() {
        assertThrows(BusinessException.class, () -> service.issue(" ", 1L, null));
        assertThrows(BusinessException.class, () -> service.issue("key", 1L, 0));
    }

    @Test
    void authenticate_acceptsValid_andRejectsExpiredOrRevoked() {
        String raw = "yc_live_demo-token";
        OpenApiKey valid = new OpenApiKey();
        valid.setId(1L);
        valid.setIsActive(true);
        valid.setKeyHash(OpenApiKeyServiceImpl.sha256Hex(raw));
        when(mapper.selectList(any(Wrapper.class))).thenReturn(List.of(valid));
        OpenApiKey result = service.authenticate(raw);
        assertNotNull(result);
        assertNotNull(result.getLastUsedAt());

        valid.setExpiresAt(LocalDateTime.now().minusDays(1));
        assertNull(service.authenticate(raw));

        valid.setExpiresAt(null);
        valid.setIsActive(false);
        assertNull(service.authenticate(raw));
        assertNull(service.authenticate(""));
    }

    @Test
    void revoke_marksInactive() {
        OpenApiKey key = new OpenApiKey();
        key.setId(5L);
        key.setIsActive(true);
        when(mapper.selectById(5L)).thenReturn(key);
        service.revoke(5L);
        assertFalse(key.getIsActive());
        assertNotNull(key.getRevokedAt());
        assertThrows(BusinessException.class, () -> service.revoke(99L));
    }
}
