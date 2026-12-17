package com.aicourse.storage.domain;

import com.aicourse.storage.infrastructure.ResourceAccessLogMapper;
import com.aicourse.storage.model.ResourceAccessLog;
import com.aicourse.storage.model.ResourceAccessStatsVO;
import com.aicourse.storage.model.ResourceStatsVO;
import com.aicourse.storage.model.Resource;
import com.aicourse.storage.model.ResourceVersion;
import com.aicourse.storage.infrastructure.ResourceMapper;
import com.aicourse.storage.domain.ResourceVersionService;
import com.aicourse.storage.model.ChapterResourceTreeVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 资源服务单元测试。
 * 注意：Mapper 的 updateById 等重载方法需使用类型安全的 any(Resource.class) 匹配器，
 * 避免 MyBatis-Plus 3.5.7 BaseMapper 中 updateById(T entity) / updateById(Collection<T>) 的重载歧义。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ResourceServiceTest {

    @Mock private ResourceMapper mapper;
    @Mock private ResourceVersionService resourceVersionService;
    @Mock private com.aicourse.storage.infrastructure.ResourceAccessLogMapper resourceAccessLogMapper;

    @InjectMocks private ResourceServiceImpl service;

    private Resource resource1;
    private Resource resource2;

    @BeforeEach
    void setUp() {
        org.apache.ibatis.builder.MapperBuilderAssistant assistant =
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), "");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                assistant, com.aicourse.storage.model.ResourceAccessLog.class);
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        resource1 = new Resource();
        resource1.setId(1L);
        resource1.setFileName("lecture1.pdf");
        resource1.setFileType("pdf");
        resource1.setUrl("/uploads/lecture1.pdf");
        resource1.setCourseId(100L);
        resource1.setChapterId(10L);
        resource1.setUploaderId(1L);
        resource1.setUploadTime(LocalDateTime.now());
        resource1.setDescription("Lecture 1 notes");
        resource1.setVisibleToAll(true);

        resource2 = new Resource();
        resource2.setId(2L);
        resource2.setFileName("video1.mp4");
        resource2.setFileType("mp4");
        resource2.setUrl("/uploads/video1.mp4");
        resource2.setCourseId(100L);
        resource2.setChapterId(20L);
        resource2.setUploaderId(1L);
        resource2.setUploadTime(LocalDateTime.now());
        resource2.setDescription("Video tutorial");
        resource2.setVisibleToAll(false);
    }

    @Test
    @DisplayName("saveWithInitialVersion：保存资源后以真实资源 ID 写入首版")
    void saveWithInitialVersion_savesResourceThenVersion() {
        ResourceVersion version = new ResourceVersion();
        when(mapper.insert(any(Resource.class))).thenAnswer(inv -> {
            inv.getArgument(0, Resource.class).setId(88L);
            return 1;
        });
        when(resourceVersionService.createNewVersion(anyLong(), anyString(), anyString(),
                anyString(), anyString(), anyLong(), anyLong())).thenReturn(version);

        service.saveWithInitialVersion(resource1, "初始上传", 7L, 123L);

        verify(mapper).insert(resource1);
        verify(resourceVersionService).createNewVersion(88L, "lecture1.pdf", "pdf",
                "/uploads/lecture1.pdf", "初始上传", 7L, 123L);
    }

    @Test
    @DisplayName("按落库 URL 查资源-命中带前导斜杠的 URL")
    void testFindByUrl() {
        when(mapper.selectList(any())).thenReturn(Collections.singletonList(resource1));

        Resource result = service.findByUrl("/uploads/lecture1.pdf");

        assertSame(resource1, result);
    }

    @Test
    @DisplayName("按落库 URL 查资源-兼容历史无前导斜杠形态")
    void testFindByUrl_LegacyBareUrl() {
        when(mapper.selectList(any())).thenReturn(Collections.singletonList(resource1));

        Resource result = service.findByUrl("uploads/lecture1.pdf");

        assertSame(resource1, result);
    }

    @Test
    @DisplayName("按落库 URL 查资源-空值直接返回 null")
    void testFindByUrl_Blank() {
        assertNull(service.findByUrl(null));
        assertNull(service.findByUrl("  "));
        verifyNoInteractions(mapper);
    }

    @Test
    @DisplayName("按课程ID查询资源列表-成功")
    void testGetByCourseId() {
        when(mapper.selectList(any())).thenReturn(Arrays.asList(resource1, resource2));
        List<Resource> result = service.list(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Resource>()
                        .eq(Resource::getCourseId, 100L));
        assertNotNull(result);
        assertEquals(2, result.size());
        assertEquals("lecture1.pdf", result.get(0).getFileName());
        assertEquals("video1.mp4", result.get(1).getFileName());
    }

    @Test
    @DisplayName("按课程ID查询资源列表-课程无资源返回空列表")
    void testGetByCourseId_Empty() {
        when(mapper.selectList(any())).thenReturn(Collections.emptyList());
        List<Resource> result = service.list(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Resource>()
                        .eq(Resource::getCourseId, 999L));
        assertNotNull(result);
        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("上传资源-成功")
    void testUploadResource() {
        Resource newResource = new Resource();
        newResource.setFileName("new-lecture.pptx");
        newResource.setFileType("pptx");
        newResource.setCourseId(100L);
        newResource.setUploaderId(1L);
        doAnswer(invocation -> {
            Resource r = invocation.getArgument(0);
            r.setId(3L);
            return 1;
        }).when(mapper).insert(any(Resource.class));
        boolean result = service.save(newResource);
        assertTrue(result);
        assertNotNull(newResource.getId());
        assertEquals(3L, newResource.getId());
        verify(mapper).insert(any(Resource.class));
    }

    @Test
    @DisplayName("上传资源-保存失败")
    void testUploadResource_Failed() {
        when(mapper.insert(any(Resource.class))).thenReturn(0);
        boolean result = service.save(new Resource());
        assertFalse(result);
    }

    @Test
    @DisplayName("获取资源树-按章节分组")
    void testGetResourceTree() {
        when(mapper.selectList(any())).thenReturn(Arrays.asList(resource1, resource2));
        List<ChapterResourceTreeVO> tree = service.getResourceTree(100L);
        assertNotNull(tree);
        assertEquals(2, tree.size());
        for (ChapterResourceTreeVO node : tree) {
            assertNotNull(node.getChapterId());
            assertNotNull(node.getResources());
        }
    }

    @Test
    @DisplayName("获取资源树-课程无资源返回空列表")
    void testGetResourceTree_Empty() {
        when(mapper.selectList(any())).thenReturn(Collections.emptyList());
        List<ChapterResourceTreeVO> tree = service.getResourceTree(999L);
        assertNotNull(tree);
        assertTrue(tree.isEmpty());
    }

    @Test
    @DisplayName("资源搜索-按关键词搜索成功")
    void testSearchResources() {
        Page<Resource> mockPage = new Page<>(1, 10);
        mockPage.setRecords(Collections.singletonList(resource1));
        mockPage.setTotal(1);
        when(mapper.selectPage(any(Page.class), any())).thenReturn(mockPage);
        Page<Resource> result = service.searchResources("lecture", 100L, 1, 10);
        assertNotNull(result);
        assertEquals(1, result.getTotal());
        assertEquals(1, result.getRecords().size());
        assertEquals("lecture1.pdf", result.getRecords().get(0).getFileName());
    }

    @Test
    @DisplayName("学生搜索：教学班可见性进 SQL（全班共享 + 本班），total 不再被页内过滤改写")
    void testSearchResourcesForStudent_classScoped() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), ""),
                Resource.class);
        Page<Resource> mockPage = new Page<>(1, 10);
        mockPage.setRecords(Collections.singletonList(resource1));
        mockPage.setTotal(7);
        when(mapper.selectPage(any(Page.class), any())).thenReturn(mockPage);

        Page<Resource> result = service.searchResourcesForStudent("lecture", 100L, 55L, 1, 10);

        assertEquals(7, result.getTotal());
        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(mapper).selectPage(any(Page.class), captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("teaching_class_id"), "SQL 必须含教学班条件，实际=" + sql);
        com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?> aw =
                (com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) captor.getValue();
        aw.getSqlSegment();
        assertTrue(aw.getParamNameValuePairs().containsValue(55L), "本班 ID 必须进参数");
    }

    @Test
    @DisplayName("学生搜索：未进班（classId=null）只放行全班共享资源")
    void testSearchResourcesForStudent_noClass_onlyShared() {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), ""),
                Resource.class);
        when(mapper.selectPage(any(Page.class), any())).thenReturn(new Page<>(1, 10));

        service.searchResourcesForStudent("lecture", 100L, null, 1, 10);

        ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.Wrapper> captor =
                ArgumentCaptor.forClass(com.baomidou.mybatisplus.core.conditions.Wrapper.class);
        verify(mapper).selectPage(any(Page.class), captor.capture());
        com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?> aw =
                (com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) captor.getValue();
        aw.getSqlSegment();
        assertTrue(aw.getParamNameValuePairs().values().stream()
                        .noneMatch(v -> v instanceof Long && (Long) v == 55L),
                "未进班时不应带入任何班级 ID");
    }

    @Test
    @DisplayName("资源搜索-按可读课程集合：空集合直接返回空页，不触达 Mapper")
    void testSearchResourcesInCourses_emptyScope() {
        Page<Resource> result = service.searchResourcesInCourses("lecture", List.of(), 1, 10);
        assertEquals(0, result.getTotal());
        assertTrue(result.getRecords().isEmpty());
        verify(mapper, never()).selectPage(any(Page.class), any());
    }

    @Test
    @DisplayName("资源搜索-校级管理员可读集合为 null：保留全平台口径")
    void testSearchResourcesInCourses_nullScope() {
        Page<Resource> mockPage = new Page<>(1, 10);
        mockPage.setRecords(Collections.singletonList(resource1));
        when(mapper.selectPage(any(Page.class), any())).thenReturn(mockPage);

        Page<Resource> result = service.searchResourcesInCourses("lecture", null, 1, 10);

        assertEquals(1, result.getRecords().size());
    }

    @Test
    @DisplayName("切换可见性-成功")
    void testToggleVisibility() {
        when(mapper.selectById(1L)).thenReturn(resource1);
        // 使用 any(Resource.class) 精准匹配单实体重载，避免 MyBatis-Plus 3.5.7 的 updateById(Collection) 重载歧义
        when(mapper.updateById(any(Resource.class))).thenReturn(1);

        service.toggleVisibility(1L, false);

        ArgumentCaptor<Resource> captor = ArgumentCaptor.forClass(Resource.class);
        verify(mapper).updateById(captor.capture());
        assertFalse(captor.getValue().getVisibleToAll());
    }

    @Test
    @DisplayName("切换可见性-资源不存在抛出异常")
    void testToggleVisibility_ResourceNotFound() {
        when(mapper.selectById(999L)).thenReturn(null);
        try {
            service.toggleVisibility(999L, true);
            fail("Expected BusinessException");
        } catch (Exception e) {
            assertTrue(e.getMessage().contains("资源不存在"));
        }
    }

    @Test
    @DisplayName("按章节获取资源-成功")
    void testGetResourcesByChapter() {
        when(mapper.selectList(any())).thenReturn(Collections.singletonList(resource1));
        List<Resource> result = service.getResourcesByChapter(100L, 10L);
        assertNotNull(result);
        assertEquals(1, result.size());
        assertEquals("lecture1.pdf", result.get(0).getFileName());
    }

    @Test
    @DisplayName("获取资源统计-成功（B-03 批量版：active 版本一次 IN 查询，按 resourceId 取用）")
    void testGetResourceStats() {
        when(mapper.selectList(any())).thenReturn(Collections.singletonList(resource1));
        ResourceVersion activeVersion = new ResourceVersion();
        activeVersion.setResourceId(1L);
        activeVersion.setFileSize(1024000L);
        when(resourceVersionService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(Collections.singletonList(activeVersion));
        com.aicourse.storage.model.ResourceStatsVO stats = service.getResourceStats(100L);
        assertNotNull(stats);
        assertEquals(1L, stats.getTotalCount());
        assertEquals(1024000L, stats.getTotalSize());
        assertNotNull(stats.getTypeDistribution());
        // 批量语义钉死：不再逐资源单查 active 版本（N+1 回归护栏）
        verify(resourceVersionService, never()).getActiveVersion(any());
    }

    @Test
    @DisplayName("资源统计-访问热度按人/资源/天/动作去重，前 5 按去重后预览+下载排序")
    void getResourceStats_accessHeat() {
        Resource second = new Resource();
        second.setId(2L);
        second.setFileName("lab.xlsx");
        second.setCourseId(100L);
        when(mapper.selectList(any())).thenReturn(List.of(resource1, second));
        when(resourceVersionService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class)))
                .thenReturn(Collections.emptyList());

        LocalDateTime day1 = LocalDateTime.of(2026, 12, 10, 9, 0);
        com.aicourse.storage.model.ResourceAccessLog v1 = accessLog(1L, 2L, "VIEW", day1);
        com.aicourse.storage.model.ResourceAccessLog v2 = accessLog(1L, 3L, "VIEW", day1.plusHours(1));
        // 同一人同一天重复预览：不得把总次数抬到 3
        com.aicourse.storage.model.ResourceAccessLog v3 = accessLog(1L, 2L, "VIEW", day1.plusHours(2));
        com.aicourse.storage.model.ResourceAccessLog d1 = accessLog(2L, 2L, "DOWNLOAD", day1);
        when(resourceAccessLogMapper.selectList(any())).thenReturn(List.of(v1, v2, v3, d1));

        com.aicourse.storage.model.ResourceStatsVO stats = service.getResourceStats(100L);

        assertEquals(2L, stats.getTotalViewCount(), "同一人同一天重复预览只计 1 次");
        assertEquals(1L, stats.getTotalDownloadCount());
        assertEquals(2, stats.getTopResources().size());
        assertEquals(1L, stats.getTopResources().get(0).getResourceId(), "去重预览2次排第一");
        assertEquals(2L, stats.getTopResources().get(0).getViewCount());
        assertEquals("lab.xlsx", stats.getTopResources().get(1).getFileName());
        assertEquals(1L, stats.getTopResources().get(1).getDownloadCount());
    }

    @Test
    @DisplayName("单资源访问统计-同日同人只计1次，跨日再次计次，按日补零")
    void getAccessStats_deduplicatesPerUserPerDay() {
        when(mapper.selectById(1L)).thenReturn(resource1);
        LocalDateTime day1 = LocalDateTime.of(2026, 12, 10, 9, 0);
        LocalDateTime day2 = LocalDateTime.of(2026, 12, 12, 10, 0);
        when(resourceAccessLogMapper.selectList(any())).thenReturn(List.of(
                accessLog(1L, 2L, "VIEW", day1),
                accessLog(1L, 2L, "VIEW", day1.plusHours(3)),
                accessLog(1L, 3L, "VIEW", day1.plusHours(4)),
                accessLog(1L, 2L, "DOWNLOAD", day1),
                accessLog(1L, 2L, "DOWNLOAD", day1.plusMinutes(5)),
                accessLog(1L, 2L, "VIEW", day2)));

        com.aicourse.storage.model.ResourceAccessStatsVO stats = service.getAccessStats(
                1L, java.time.LocalDate.of(2026, 12, 10), java.time.LocalDate.of(2026, 12, 12));

        assertEquals(1L, stats.getResourceId());
        assertEquals("lecture1.pdf", stats.getFileName());
        assertEquals(3L, stats.getViewCount(), "u2 两天 + u3 一天");
        assertEquals(1L, stats.getDownloadCount());
        assertEquals(2L, stats.getViewerCount());
        assertEquals(1L, stats.getDownloaderCount());
        assertEquals(3, stats.getDaily().size());
        assertEquals(2L, stats.getDaily().get(0).getViewCount());
        assertEquals(1L, stats.getDaily().get(0).getDownloadCount());
        assertEquals(0L, stats.getDaily().get(1).getViewCount(), "无访问日补 0");
        assertEquals(1L, stats.getDaily().get(2).getViewCount());
    }

    @Test
    @DisplayName("单资源访问统计-资源不存在404、区间倒置或超366天400")
    void getAccessStats_rejectsInvalidScope() {
        when(mapper.selectById(9L)).thenReturn(null);
        com.aicourse.shared.web.exception.BusinessException notFound = assertThrows(
                com.aicourse.shared.web.exception.BusinessException.class,
                () -> service.getAccessStats(9L, null, null));
        assertEquals(com.aicourse.shared.web.ApiCode.NOT_FOUND, notFound.getCode());

        when(mapper.selectById(1L)).thenReturn(resource1);
        com.aicourse.shared.web.exception.BusinessException reversed = assertThrows(
                com.aicourse.shared.web.exception.BusinessException.class,
                () -> service.getAccessStats(1L,
                        java.time.LocalDate.of(2026, 12, 12), java.time.LocalDate.of(2026, 12, 10)));
        assertEquals(com.aicourse.shared.web.ApiCode.BAD_REQUEST, reversed.getCode());

        com.aicourse.shared.web.exception.BusinessException tooWide = assertThrows(
                com.aicourse.shared.web.exception.BusinessException.class,
                () -> service.getAccessStats(1L,
                        java.time.LocalDate.of(2025, 1, 1), java.time.LocalDate.of(2026, 12, 11)));
        assertEquals(com.aicourse.shared.web.ApiCode.BAD_REQUEST, tooWide.getCode());
    }

    @Test
    @DisplayName("记录访问-资源不存在不写库；写库异常被吞掉不影响调用方")
    void recordAccess_bestEffort() {
        when(mapper.selectById(9L)).thenReturn(null);
        service.recordAccess(9L, 2L, "VIEW");
        verify(resourceAccessLogMapper, never()).insert(any(com.aicourse.storage.model.ResourceAccessLog.class));

        when(mapper.selectById(1L)).thenReturn(resource1);
        when(resourceAccessLogMapper.insert(any(com.aicourse.storage.model.ResourceAccessLog.class)))
                .thenThrow(new RuntimeException("db down"));
        assertDoesNotThrow(() -> service.recordAccess(1L, 2L, "download"));

        ArgumentCaptor<com.aicourse.storage.model.ResourceAccessLog> captor =
                ArgumentCaptor.forClass(com.aicourse.storage.model.ResourceAccessLog.class);
        verify(resourceAccessLogMapper).insert(captor.capture());
        assertEquals("DOWNLOAD", captor.getValue().getAction());
        assertEquals(100L, captor.getValue().getCourseId());
    }

    private com.aicourse.storage.model.ResourceAccessLog accessLog(Long resourceId, String action) {
        com.aicourse.storage.model.ResourceAccessLog log = new com.aicourse.storage.model.ResourceAccessLog();
        log.setResourceId(resourceId);
        log.setCourseId(100L);
        log.setAction(action);
        return log;
    }

    private com.aicourse.storage.model.ResourceAccessLog accessLog(Long resourceId, Long userId,
                                                             String action, LocalDateTime createdAt) {
        com.aicourse.storage.model.ResourceAccessLog log = accessLog(resourceId, action);
        log.setUserId(userId);
        log.setCreatedAt(createdAt);
        return log;
    }
}
