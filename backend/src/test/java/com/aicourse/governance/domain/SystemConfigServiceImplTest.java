package com.aicourse.governance.domain;

import com.aicourse.governance.model.SystemConfig;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.governance.infrastructure.SystemConfigMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SystemConfigServiceImplTest {

    @Mock
    private SystemConfigMapper systemConfigMapper;

    @Mock
    private CacheManager cacheManager;

    @Mock
    private Cache cache;

    private SystemConfigServiceImpl service;

    @BeforeEach
    void setUp() {
        service = spy(new SystemConfigServiceImpl());
        ReflectionTestUtils.setField(service, "baseMapper", systemConfigMapper);
        ReflectionTestUtils.setField(service, "cacheManager", cacheManager);
    }

    private SystemConfig config(String key, String value, boolean isPublic) {
        SystemConfig c = new SystemConfig();
        c.setConfigKey(key);
        c.setConfigValue(value);
        c.setConfigGroup("site");
        c.setIsPublic(isPublic);
        return c;
    }

    @Test
    @DisplayName("单值读取：命中返回值，未命中返回 null")
    void getConfigValue_hitAndMiss() {
        doReturn(config("site.name", "泛知", true)).when(service).getOne(any());
        assertEquals("泛知", service.getConfigValue("site.name"));

        doReturn(null).when(service).getOne(any());
        assertNull(service.getConfigValue("missing"));
    }

    @Test
    @DisplayName("按键读实体：空/空白键直接返回 null，有效键查库")
    void getConfigByKey_blankAndValid() {
        assertNull(service.getConfigByKey(null));
        assertNull(service.getConfigByKey("   "));

        SystemConfig row = config("site.name", "泛知", true);
        doReturn(row).when(service).getOne(any());
        assertSame(row, service.getConfigByKey("site.name"));
    }

    @Test
    @DisplayName("更新配置：不存在抛异常，存在则写回值")
    void updateConfig_missingAndExisting() {
        doReturn(null).when(service).getOne(any());
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateConfig("missing", "1"));
        assertTrue(error.getMessage().contains("missing"));

        SystemConfig row = config("site.name", "旧", true);
        doReturn(row).when(service).getOne(any());
        service.updateConfig("site.name", "新");
        assertEquals("新", row.getConfigValue());
        verify(service).updateById(row);
    }

    @Test
    @DisplayName("批量更新：null/空直接返回，非空逐项更新并清缓存")
    void batchUpdateConfigs_nullEmptyAndValues() {
        service.batchUpdateConfigs(null);
        service.batchUpdateConfigs(Map.of());
        verify(service, never()).updateConfig(anyString(), anyString());

        when(cacheManager.getCache("systemConfig")).thenReturn(cache);
        SystemConfig row = config("site.name", "旧", true);
        doReturn(row).when(service).getOne(any());
        service.batchUpdateConfigs(Map.of("site.name", "新"));

        verify(service).updateConfig("site.name", "新");
        verify(cache).clear();
    }

    @Test
    @DisplayName("批量更新：缓存未配置或缓存不存在时安全跳过")
    void batchUpdateConfigs_withoutCache() {
        SystemConfig row = config("site.name", "旧", true);
        doReturn(row).when(service).getOne(any());
        when(cacheManager.getCache("systemConfig")).thenReturn(null);
        service.batchUpdateConfigs(Map.of("site.name", "新"));
        verify(service).updateConfig("site.name", "新");

        ReflectionTestUtils.setField(service, "cacheManager", null);
        service.batchUpdateConfigs(Map.of("site.name", "再新"));
    }

    @Test
    @DisplayName("默认值读取与公开配置、搜索委托")
    void readHelpers_delegate() {
        doReturn(null).when(service).getOne(any());
        assertEquals("fallback", service.getConfigValueOrDefault("missing", "fallback"));

        doReturn(config("site.name", "泛知", true)).when(service).getOne(any());
        assertEquals("泛知", service.getConfigValueOrDefault("site.name", "fallback"));

        doReturn(List.of(config("site.name", "泛知", true))).when(service)
                .list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
        assertEquals(1, service.getPublicConfigs().size());
        assertEquals(1, service.searchConfigs("泛知").size());
    }
}
