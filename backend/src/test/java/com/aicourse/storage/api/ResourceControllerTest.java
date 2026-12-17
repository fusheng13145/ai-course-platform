package com.aicourse.storage.api;
import com.aicourse.storage.domain.FileUploadSessionService;
import com.aicourse.storage.domain.FileVirusScanService;
import com.aicourse.storage.domain.ResourceLifecycleService;
import com.aicourse.storage.domain.ResourceVersionService;
import com.aicourse.storage.model.ResourceAccessStatsVO;
import com.aicourse.storage.model.ResourceStatsVO;
import com.aicourse.testsupport.ControllerTestBase;

import com.aicourse.shared.persistence.StorageLayout;
import com.aicourse.storage.api.ResourceController;
import com.aicourse.storage.domain.FileStorageService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.course.model.Course;
import com.aicourse.storage.model.Resource;
import com.aicourse.storage.model.ChapterResourceTreeVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
/**
 * 资源域三控制器接口测试（升级版）：ResourceController / ResourceUploadController / ResourceMutationController。
 * 原生成器弱断言（status != 401 && status != 403）已全部替换为真实业务断言：
 * 对依赖的 ResourceService 方法打桩返回合理业务对象，断言 200/code=200，并校验关键字段透传、verify 路由委托。
 * 说明：downloadResource 返回 ResponseEntity（非 ApiResponse），且依赖磁盘文件，故断言资源不存在时返回 404 并校验委托。
 * 对带有 @PreAuthorize("hasAnyRole('TEACHER','ADMIN')") 的端点新增/保留 STUDENT 越权 403 测试。
 */
@WebMvcTest({ResourceController.class, ResourceUploadController.class, ResourceMutationController.class})
@Import(com.aicourse.shared.security.ResourceAccessSupport.class)
class ResourceControllerTest extends ControllerTestBase {

    @MockitoBean
    private com.aicourse.storage.domain.ResourceService resourceService;

    // 修复 P1-6：ResourceController 新增课程归属校验依赖，@WebMvcTest 需显式 mock
    @MockitoBean
    private com.aicourse.course.domain.CourseService courseService;
    @MockitoBean
    private com.aicourse.enrollment.domain.CourseEnrollmentService courseEnrollmentService;
    // 资源归属章节：上传与绑定接口新增的校验依赖
    @MockitoBean
    private com.aicourse.course.domain.CourseChapterService courseChapterService;
    // B-13㉑：上传成功后需落首版 resource_versions，@WebMvcTest 需显式 mock
    @MockitoBean
    private com.aicourse.storage.domain.ResourceVersionService resourceVersionService;

    @MockitoBean
    private FileStorageService fileStorageService;
    // SC-05b：资源生命周期变更与删除后语料同步
    @MockitoBean
    private com.aicourse.storage.domain.ResourceLifecycleService resourceLifecycleService;
    @MockitoBean
    private com.aicourse.enrollment.domain.TeachingClassService teachingClassService;
    @MockitoBean
    private com.aicourse.shared.security.AdminScopeGuard adminScopeGuard;
    @MockitoBean
    private com.aicourse.shared.security.CourseAccessControl courseAccessControl;
    @MockitoBean
    private com.aicourse.storage.domain.FileUploadSessionService fileUploadSessionService;
    // 病毒扫描：/resources/upload 落盘前 fail-closed 检查，@WebMvcTest 需显式 mock
    @MockitoBean
    private com.aicourse.storage.domain.FileVirusScanService fileVirusScanService;

    @BeforeEach
    void stubStorage() {
        org.mockito.Mockito.when(fileStorageService.upload(
                        org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.any(InputStream.class),
                        org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyLong()))
                .thenAnswer(inv -> {
                    String key = inv.getArgument(0);
                    byte[] bytes = ((InputStream) inv.getArgument(1)).readAllBytes();
                    StorageLayout.writeBytes(key, bytes);
                    return key;
                });
        org.mockito.Mockito.when(fileStorageService.downloadByUrl(
                        org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(inv -> StorageLayout.openRead((String) inv.getArgument(0)));
        org.mockito.Mockito.when(fileStorageService.deleteByUrl(
                        org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(inv -> StorageLayout.deleteByUrl((String) inv.getArgument(0)));
    }

    private Resource sampleResource(Long id, String fileName) {
        Resource r = new Resource();
        r.setId(id);
        r.setFileName(fileName);
        r.setUrl("/uploads/" + id + ".txt");
        r.setCourseId(1L);
        r.setChapterId(1L);
        return r;
    }

    @Test
    @DisplayName("GET /resources/course/1 - 返回200且课程资源列表透传")
    void listByCourse_authorized_returns_200() throws Exception {
        when(resourceService.list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class))).thenReturn(List.of(sampleResource(1L, "课件.pdf")));
        mockMvc.perform(get("/resources/course/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].id").value(1));
        verify(resourceService).list(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
    }


    @Test
    @DisplayName("GET /resources/course/1 - 未认证返回401")
    void listByCourse_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/resources/course/1"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("GET /resources/1 - 返回200且资源详情透传")
    void getResourceById_authorized_returns_200() throws Exception {
        when(resourceService.getById(1L)).thenReturn(sampleResource(1L, "课件.pdf"));
        mockMvc.perform(get("/resources/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.id").value(1))
                .andExpect(jsonPath("$.data.fileName").value("课件.pdf"));
        verify(resourceService).getById(eq(1L));
    }


    @Test
    @DisplayName("GET /resources/1 - 未认证返回401")
    void getResourceById_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/resources/1"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("GET /resources/tree/1 - 返回200且资源树透传")
    void getResourceTree_authorized_returns_200() throws Exception {
        when(resourceService.getResourceTree(1L)).thenReturn(
                List.of(new ChapterResourceTreeVO(1L, Collections.emptyList())));
        mockMvc.perform(get("/resources/tree/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].chapterId").value(1));
        verify(resourceService).getResourceTree(eq(1L));
    }


    @Test
    @DisplayName("GET /resources/tree/1 - 未认证返回401")
    void getResourceTree_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/resources/tree/1"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("GET /resources/search - 返回200且搜索分页结果透传")
    void searchResources_authorized_returns_200() throws Exception {
        Page<Resource> p = new Page<>(1, 1);
        p.setRecords(List.of(sampleResource(2L, "习题.pdf")));
        p.setTotal(1);
        when(resourceService.searchResources("test", 1L, 1, 1)).thenReturn(p);
        mockMvc.perform(get("/resources/search?keyword=test&courseId=1&page=1&size=1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.list").isArray())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value(2));
        verify(resourceService).searchResources(eq("test"), eq(1L), eq(1), eq(1));
    }


    @Test
    @DisplayName("GET /resources/search?keyword=test&courseId=1&page=1&size=1 - 未认证返回401")
    void searchResources_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/resources/search?keyword=test&courseId=1&page=1&size=1"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("GET /resources/stats/course/1 - 返回200且资源统计透传")
    void getResourceStats_authorized_returns_200() throws Exception {
        when(resourceService.getResourceStats(1L)).thenReturn(new com.aicourse.storage.model.ResourceStatsVO(5L, 1024L, Map.of()));
        mockMvc.perform(get("/resources/stats/course/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").exists())
                .andExpect(jsonPath("$.data.totalCount").value(5));
        verify(resourceService).getResourceStats(eq(1L));
    }


    @Test
    @DisplayName("GET /resources/stats/course/1 - 未认证返回401")
    void getResourceStats_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/resources/stats/course/1"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("GET /resources/1/access-stats - 返回200且区间与去重计数透传")
    void getResourceAccessStats_authorized_returns_200() throws Exception {
        when(resourceService.getById(1L)).thenReturn(sampleResource(1L, "课件.pdf"));
        com.aicourse.storage.model.ResourceAccessStatsVO vo = new com.aicourse.storage.model.ResourceAccessStatsVO();
        vo.setResourceId(1L);
        vo.setFileName("课件.pdf");
        vo.setFrom(LocalDate.of(2026, 12, 1));
        vo.setTo(LocalDate.of(2026, 12, 11));
        vo.setViewCount(3L);
        vo.setDownloadCount(1L);
        vo.setViewerCount(2L);
        vo.setDownloaderCount(1L);
        vo.setDaily(List.of(new com.aicourse.storage.model.ResourceAccessStatsVO.DailyAccess(
                LocalDate.of(2026, 12, 1), 3L, 1L)));
        when(resourceService.getAccessStats(eq(1L), eq(LocalDate.of(2026, 12, 1)),
                eq(LocalDate.of(2026, 12, 11)))).thenReturn(vo);

        mockMvc.perform(get("/resources/1/access-stats?from=2026-12-01&to=2026-12-11")
                        .with(withUser(2L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.viewCount").value(3))
                .andExpect(jsonPath("$.data.viewerCount").value(2))
                .andExpect(jsonPath("$.data.daily[0].date").value("2026-12-01"));

        verify(courseAccessControl).assertCanManageCourse(eq(1L), any());
        verify(resourceService).getAccessStats(eq(1L), eq(LocalDate.of(2026, 12, 1)),
                eq(LocalDate.of(2026, 12, 11)));
    }

    @Test
    @DisplayName("GET /resources/9/access-stats - 资源不存在返回404")
    void getResourceAccessStats_missing_returns_404() throws Exception {
        when(resourceService.getById(9L)).thenReturn(null);
        mockMvc.perform(get("/resources/9/access-stats").with(withUser(2L, "TEACHER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
        verify(resourceService, never()).getAccessStats(any(), any(), any());
    }

    @Test
    @DisplayName("GET /resources/1/access-stats - 非课程负责人返回403")
    void getResourceAccessStats_other_teacher_forbidden_403() throws Exception {
        when(resourceService.getById(1L)).thenReturn(sampleResource(1L, "课件.pdf"));
        doThrow(new com.aicourse.shared.web.exception.BusinessException(
                com.aicourse.shared.web.ApiCode.FORBIDDEN, "无权操作该课程"))
                .when(courseAccessControl).assertCanManageCourse(eq(1L), any());
        mockMvc.perform(get("/resources/1/access-stats").with(withUser(7L, "TEACHER")))
                .andExpect(status().isForbidden());
        verify(resourceService, never()).getAccessStats(any(), any(), any());
    }


    @Test
    @DisplayName("PATCH /resources/1/visibility - 返回200且可见性切换委托被调用")
    void toggleVisibility_authorized_returns_200() throws Exception {
        // 修复越权改造回归：toggleVisibility 先查资源存在性，需 stub getById
        when(resourceService.getById(1L)).thenReturn(sampleResource(1L, "课件.pdf"));
        mockMvc.perform(patch("/resources/1/visibility")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"visibleToAll\":true}")
                        .with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(resourceService).toggleVisibility(eq(1L), eq(Boolean.TRUE));
    }


    @Test
    @DisplayName("PATCH /resources/1/visibility - STUDENT 越权返回403")
    void toggleVisibility_student_forbidden_403() throws Exception {
        mockMvc.perform(patch("/resources/1/visibility").contentType(MediaType.APPLICATION_JSON).content("{\"visibleToAll\":true}").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }


    @Test
    @DisplayName("PATCH /resources/1/visibility - 未认证返回401")
    void toggleVisibility_unauthorized_returns_401() throws Exception {
        mockMvc.perform(patch("/resources/1/visibility").contentType(MediaType.APPLICATION_JSON).content("{\"visibleToAll\":true}"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("GET /resources/chapter/1?courseId=1 - 返回200且章节资源列表透传")
    void getResourcesByChapter_authorized_returns_200() throws Exception {
        when(resourceService.getResourcesByChapter(1L, 1L)).thenReturn(List.of(sampleResource(3L, "视频.mp4")));
        mockMvc.perform(get("/resources/chapter/1?courseId=1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data").isArray())
                .andExpect(jsonPath("$.data[0].id").value(3));
        verify(resourceService).getResourcesByChapter(eq(1L), eq(1L));
    }


    @Test
    @DisplayName("GET /resources/chapter/1?courseId=1 - 未认证返回401")
    void getResourcesByChapter_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/resources/chapter/1?courseId=1"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /resources/upload?file=test&courseId=1&description=test - 未认证返回401")
    void uploadResource_unauthorized_returns_401() throws Exception {
        mockMvc.perform(post("/resources/upload?file=test&courseId=1&description=test"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("POST /resources/upload?file=test&courseId=1&description=test - STUDENT角色返回403")
    void uploadResource_student_forbidden_403() throws Exception {
        mockMvc.perform(post("/resources/upload?file=test&courseId=1&description=test").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("POST /resources/upload - 教师上传成功后落 resource_versions 首版（含大小与上传人）")
    void uploadResource_successWritesInitialVersion() throws Exception {
        Course course = new Course();
        course.setId(1L);
        course.setTeacherId(1L);
        when(courseService.getById(1L)).thenReturn(course);
        doAnswer(inv -> {
            inv.getArgument(0, Resource.class).setId(9L);
            return null;
        }).when(resourceService).saveWithInitialVersion(any(Resource.class), eq("初始上传"), eq(1L), eq(8L));

        MockMultipartFile file = new MockMultipartFile("file", "a.pdf", "application/pdf",
                "%PDF-1.4".getBytes(StandardCharsets.US_ASCII));

        MvcResult result = mockMvc.perform(multipart("/resources/upload").file(file)
                        .param("courseId", "1").param("description", "讲义")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();

        // 资源与首版由服务层同事务写入；控制器传入资源、版本说明、上传人与真实字节数
        org.mockito.ArgumentCaptor<Resource> resourceCaptor =
                org.mockito.ArgumentCaptor.forClass(Resource.class);
        verify(resourceService).saveWithInitialVersion(resourceCaptor.capture(), eq("初始上传"), eq(1L), eq(8L));
        org.junit.jupiter.api.Assertions.assertEquals("a.pdf", resourceCaptor.getValue().getFileName());
        org.junit.jupiter.api.Assertions.assertEquals(1L,
                resourceCaptor.getValue().getUploaderId().longValue());

        JsonNode node = new ObjectMapper().readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        String url = node.path("data").path("url").asText();
        if (url.startsWith("/uploads/")) {
            Files.deleteIfExists(StorageLayout.resolveUrl(url));
        }
    }


    @Test
    @DisplayName("POST /resources/upload - 首版写入失败返回 500 并清理已上传对象")
    void uploadResource_initialVersionFailure_cleansStoredObject() throws Exception {
        Course course = new Course();
        course.setId(1L);
        course.setTeacherId(1L);
        when(courseService.getById(1L)).thenReturn(course);
        doThrow(new org.springframework.dao.DeadlockLoserDataAccessException("deadlock", null))
                .when(resourceService).saveWithInitialVersion(any(Resource.class), anyString(), anyLong(), anyLong());
        when(fileStorageService.delete(anyString())).thenAnswer(inv ->
                StorageLayout.deleteByUrl(StorageLayout.publicUrl(inv.getArgument(0))));

        MockMultipartFile file = new MockMultipartFile("file", "a.pdf", "application/pdf",
                "%PDF-1.4".getBytes(StandardCharsets.US_ASCII));

        mockMvc.perform(multipart("/resources/upload").file(file)
                        .param("courseId", "1").param("description", "讲义")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));

        verify(fileStorageService).delete(anyString());
    }

    @Test
    @DisplayName("POST /resources/upload - 病毒扫描命中时拒绝上传，且不落盘、不落库")
    void uploadResource_virusScanRejected_returns_400_and_skipsStorage() throws Exception {
        Course course = new Course();
        course.setId(1L);
        course.setTeacherId(1L);
        when(courseService.getById(1L)).thenReturn(course);
        org.mockito.Mockito.doThrow(new com.aicourse.shared.web.exception.BusinessException(
                        com.aicourse.shared.web.ApiCode.BAD_REQUEST, "文件未通过病毒扫描（Eicar-Test-Signature），已拒绝上传"))
                .when(fileVirusScanService).scanOrThrow(
                        org.mockito.ArgumentMatchers.any(org.springframework.web.multipart.MultipartFile.class),
                        org.mockito.ArgumentMatchers.anyString());

        MockMultipartFile file = new MockMultipartFile("file", "a.pdf", "application/pdf",
                "%PDF-1.4".getBytes(StandardCharsets.US_ASCII));

        mockMvc.perform(multipart("/resources/upload").file(file)
                        .param("courseId", "1").param("description", "讲义")
                        .with(withUser(1L, "TEACHER")))
                // 与同文件其他校验分支同口径：业务错误走 ApiResponse.error，HTTP 200 + body.code
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        verify(fileVirusScanService).scanOrThrow(
                org.mockito.ArgumentMatchers.any(org.springframework.web.multipart.MultipartFile.class),
                org.mockito.ArgumentMatchers.eq("a.pdf"));
        verifyNoInteractions(fileStorageService);
        verify(resourceService, never()).saveWithInitialVersion(any(), any(), any(), any());
    }


    @Test
    @DisplayName("GET /resources/download/1 - 资源不存在返回404且委托getById")
    void downloadResource_authorized_resource_not_found() throws Exception {
        when(resourceService.getById(1L)).thenReturn(null);
        mockMvc.perform(get("/resources/download/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isNotFound());
        verify(resourceService).getById(eq(1L));
    }


    @Test
    @DisplayName("GET /resources/download/1 - 存储层异常返回500（不再把故障伪装成404）")
    void downloadResource_storageFailure_returns_500() throws Exception {
        when(resourceService.getById(1L)).thenReturn(sampleResource(1L, "课件.pdf"));
        when(fileStorageService.downloadByUrl(anyString())).thenThrow(new RuntimeException("disk broken"));
        mockMvc.perform(get("/resources/download/1").with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isInternalServerError());
    }


    @Test
    @DisplayName("GET /resources/download/1 - 未认证返回401")
    void downloadResource_unauthorized_returns_401() throws Exception {
        mockMvc.perform(get("/resources/download/1"))
                .andExpect(status().isUnauthorized());
    }


    @Test
    @DisplayName("DELETE /resources/1 - 返回200且删除委托被调用")
    void deleteResource_authorized_returns_200() throws Exception {
        when(resourceService.getById(1L)).thenReturn(sampleResource(1L, "课件.pdf"));
        when(resourceService.removeById(1L)).thenReturn(true);
        mockMvc.perform(delete("/resources/1").with(withUser(1L, "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        verify(resourceService).getById(eq(1L));
        verify(resourceService).removeById(eq(1L));
    }


    @Test
    @DisplayName("DELETE /resources/1 - STUDENT 越权返回403")
    void deleteResource_student_forbidden_403() throws Exception {
        mockMvc.perform(delete("/resources/1").with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }


    @Test
    @DisplayName("PATCH /resources/1/lifecycle - 教师下线返回200，透传 ragSync 与 stale")
    void changeLifecycle_teacher_returns_sync() throws Exception {
        com.aicourse.course.model.Course course = new com.aicourse.course.model.Course();
        course.setId(1L);
        course.setTeacherId(1L);
        when(courseService.getById(1L)).thenReturn(course);
        when(resourceService.getById(1L)).thenReturn(sampleResource(1L, "课件.pdf"));
        when(resourceLifecycleService.transition(eq(1L), eq("OFFLINE"), eq("学期结束"), eq(1L)))
                .thenReturn(java.util.Map.of("lifecycleStatus", "OFFLINE", "ragSync", "ENGINE", "stale", 0));

        mockMvc.perform(patch("/resources/1/lifecycle")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"OFFLINE\",\"reason\":\"学期结束\"}")
                        .with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.lifecycleStatus").value("OFFLINE"))
                .andExpect(jsonPath("$.data.ragSync").value("ENGINE"))
                .andExpect(jsonPath("$.data.stale").value(0));
    }

    @Test
    @DisplayName("PATCH /resources/1/lifecycle - 学生越权返回403")
    void changeLifecycle_student_forbidden_403() throws Exception {
        mockMvc.perform(patch("/resources/1/lifecycle")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"OFFLINE\"}")
                        .with(withUser(2L, "STUDENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("DELETE /resources/1 - 删除后触发课程语料同步")
    void deleteResource_triggersCorpusReconcile() throws Exception {
        com.aicourse.course.model.Course course = new com.aicourse.course.model.Course();
        course.setId(1L);
        course.setTeacherId(1L);
        when(courseService.getById(1L)).thenReturn(course);
        when(resourceService.getById(1L)).thenReturn(sampleResource(1L, "课件.pdf"));
        when(resourceService.removeById(1L)).thenReturn(true);
        mockMvc.perform(delete("/resources/1").with(withUser(1L, "TEACHER")))
                .andExpect(status().isOk());
        verify(resourceLifecycleService).reconcile(eq(1L));
    }

    @Test
    @DisplayName("DELETE /resources/1 - 未认证返回401")
    void deleteResource_unauthorized_returns_401() throws Exception {
        mockMvc.perform(delete("/resources/1"))
                .andExpect(status().isUnauthorized());
    }

}
