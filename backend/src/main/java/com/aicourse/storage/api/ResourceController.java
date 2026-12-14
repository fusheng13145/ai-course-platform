package com.aicourse.storage.api;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.shared.web.PageSupport;
import com.aicourse.shared.web.PagedResponse;
import com.aicourse.storage.model.ResourceVOs;
import com.aicourse.storage.model.Resource;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.security.ResourceAccessSupport;
import com.aicourse.storage.domain.FileStorageService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.storage.domain.ResourcePreviewRenderer;
import com.aicourse.storage.model.ChapterResourceTreeVO;
import com.aicourse.storage.model.ResourceAccessStatsVO;
import com.aicourse.storage.model.ResourceStatsVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.format.annotation.DateTimeFormat;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * 课程资源查询控制器
 * 提供课程文件资源的列表、详情、资源树、搜索、统计、章节列表与下载能力
 */
@RestController
@RequestMapping("/resources")
@Tag(name = "教学资源")
public class ResourceController {

    private static final Logger log = LoggerFactory.getLogger(ResourceController.class);

    private final ResourceService resourceService;
    private final CourseAccessControl courseAccessControl;
    private final ResourceAccessSupport resourceAccessSupport;
    private final FileStorageService fileStorageService;
    private final ResourcePreviewRenderer previewRenderer;

    public ResourceController(ResourceService resourceService,
                              CourseAccessControl courseAccessControl,
                              ResourceAccessSupport resourceAccessSupport,
                              FileStorageService fileStorageService) {
        this.resourceService = resourceService;
        this.courseAccessControl = courseAccessControl;
        this.resourceAccessSupport = resourceAccessSupport;
        this.fileStorageService = fileStorageService;
        this.previewRenderer = new ResourcePreviewRenderer();
    }

    /**
     * 根据课程ID查询关联资源列表
     */
    @GetMapping("/course/{courseId}")
    public ResponseEntity<ApiResponse<List<ResourceVOs.ResourceVO>>> listByCourse(@PathVariable Long courseId, Authentication auth) {
        if (!resourceAccessSupport.canAccessCourse(courseId, auth)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error(ApiCode.FORBIDDEN, "无权访问该课程资源"));
        }
        List<Resource> resourceList = resourceService.list(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<Resource>()
                        .eq(Resource::getCourseId, courseId)
        );
        return ResponseEntity.ok(ApiResponse.success(
                ResourceVOs.ResourceVO.from(filterForStudent(resourceList, courseId, auth))));
    }

    /**
     * 根据资源ID查询详情
     */
    @GetMapping("/{id}")
    public ApiResponse<ResourceVOs.ResourceVO> getResourceById(@PathVariable Long id, Authentication auth) {
        Resource resource = resourceService.getById(id);
        if (resource == null) {
            return ApiResponse.error(ApiCode.NOT_FOUND, "资源不存在");
        }
        if (!resourceAccessSupport.canAccessResource(resource, auth)) {
            return ApiResponse.error(ApiCode.FORBIDDEN, "无权访问该资源");
        }
        return ApiResponse.success(ResourceVOs.ResourceVO.from(resource));
    }

    /**
     * 获取课程的资源树（按章节组织）
     * @param courseId 课程ID
     * @return 资源树列表
     */
    @GetMapping("/tree/{courseId}")
    public ResponseEntity<ApiResponse<List<ChapterResourceTreeVO>>> getResourceTree(@PathVariable Long courseId,
                                                                                   Authentication auth) {
        if (!resourceAccessSupport.canAccessCourse(courseId, auth)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error(ApiCode.FORBIDDEN, "无权访问该课程资源"));
        }
        List<ChapterResourceTreeVO> tree = resourceService.getResourceTree(courseId);
        if (resourceAccessSupport.isStudent(auth) && !resourceAccessSupport.isTeacher(auth)
                && !resourceAccessSupport.isAdmin(auth)) {
            tree = tree.stream()
                    .map(node -> new ChapterResourceTreeVO(node.getChapterId(),
                            filterForStudent(node.getResources(), courseId, auth)))
                    .toList();
        }
        return ResponseEntity.ok(ApiResponse.success(tree));
    }

    /**
     * 资源搜索（按标题/描述模糊搜索）
     * @param keyword 搜索关键词
     * @param courseId 限定课程ID（可选）
     * @param page 页码
     * @param size 每页大小
     * @return 分页搜索结果
     */
    @GetMapping("/search")
    public ResponseEntity<ApiResponse<PagedResponse<ResourceVOs.ResourceVO>>> searchResources(
            @RequestParam String keyword,
            @RequestParam(required = false) Long courseId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            Authentication auth) {
        if (courseId == null) {
            // 跨课程搜索会枚举全站资源（含 /uploads 路径），属越权风险：仅管理员允许，
            // 院系管理员进一步收口到本学院可读课程（校级管理员 readableCourseIds=null 才全量）。
            if (auth == null || !(auth.getPrincipal() instanceof Long) || !resourceAccessSupport.isAdmin(auth)) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .body(ApiResponse.error(ApiCode.FORBIDDEN, "请指定课程ID进行资源搜索"));
            }
            List<Long> readableCourseIds = courseAccessControl.readableCourseIds(auth);
            Page<Resource> result = resourceService.searchResourcesInCourses(
                    keyword, readableCourseIds, page, size);
            return ResponseEntity.ok(ApiResponse.success(
                    PageSupport.toPage(result, ResourceVOs.ResourceVO::from)));
        }
        if (!resourceAccessSupport.canAccessCourse(courseId, auth)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error(ApiCode.FORBIDDEN, "无权访问该课程资源"));
        }
        Page<Resource> result;
        if (resourceAccessSupport.isStudent(auth) && !resourceAccessSupport.isTeacher(auth)
                && !resourceAccessSupport.isAdmin(auth)) {
            // 学生：教学班可见性在 SQL 层收窄，避免「先分页后过滤」导致 total 只剩本页条数
            Long classId = resourceAccessSupport.studentTeachingClassId(courseId, auth);
            result = resourceService.searchResourcesForStudent(keyword, courseId, classId, page, size);
        } else {
            result = resourceService.searchResources(keyword, courseId, page, size);
        }
        return ResponseEntity.ok(ApiResponse.success(
                PageSupport.toPage(result, ResourceVOs.ResourceVO::from)));
    }

    /**
     * 获取课程资源统计信息（类型分布、大小总计等）
     * @param courseId 课程ID
     * @return 统计数据
     */
    @GetMapping("/stats/course/{courseId}")
    public ResponseEntity<ApiResponse<ResourceStatsVO>> getResourceStats(@PathVariable Long courseId, Authentication auth) {
        if (!resourceAccessSupport.canAccessCourse(courseId, auth)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error(ApiCode.FORBIDDEN, "无权访问该课程资源"));
        }
        ResourceStatsVO stats = resourceService.getResourceStats(courseId);
        return ResponseEntity.ok(ApiResponse.success(stats));
    }

    /**
     * 单资源访问统计（L1-12）：按人/资源/天/动作去重，默认最近 30 天。
     *
     * @param resourceId 资源ID
     * @param from       起始日（含，可选，ISO yyyy-MM-dd）
     * @param to         结束日（含，可选，ISO yyyy-MM-dd）
     * @param auth       当前登录人
     * @return 去重后的访问统计
     */
    @GetMapping("/{resourceId}/access-stats")
    public ResponseEntity<ApiResponse<ResourceAccessStatsVO>> getResourceAccessStats(
            @PathVariable Long resourceId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            Authentication auth) {
        Resource resource = resourceService.getById(resourceId);
        if (resource == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(ApiResponse.error(ApiCode.NOT_FOUND, "资源不存在"));
        }
        courseAccessControl.assertCanManageCourse(resource.getCourseId(), auth);
        return ResponseEntity.ok(ApiResponse.success(resourceService.getAccessStats(resourceId, from, to)));
    }

    /**
     * 获取课程下某章节的资源列表
     * @param courseId 课程ID
     * @param chapterId 章节ID
     * @return 章节下的资源列表
     */
    @GetMapping("/chapter/{chapterId}")
    public ResponseEntity<ApiResponse<List<ResourceVOs.ResourceVO>>> getResourcesByChapter(
            @RequestParam Long courseId, @PathVariable Long chapterId, Authentication auth) {
        if (!resourceAccessSupport.canAccessCourse(courseId, auth)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(ApiResponse.error(ApiCode.FORBIDDEN, "无权访问该课程资源"));
        }
        List<Resource> resources = resourceService.getResourcesByChapter(courseId, chapterId);
        return ResponseEntity.ok(ApiResponse.success(
                ResourceVOs.ResourceVO.from(filterForStudent(resources, courseId, auth))));
    }

    /**
     * 站内预览课程资源。
     *
     * <p>与下载端点共享同一套对象级 ACL：资源不存在 404、无权访问 403。
     * PDF/图片/音视频返回 {@code inline} 原始字节；Word/Excel 由服务端转成 HTML 后返回，
     * 文本节点全部转义，避免把文档内容当页面脚本执行。</p>
     */
    @GetMapping("/{id}/preview")
    public ResponseEntity<Object> previewResource(@PathVariable Long id, Authentication auth) {
        Resource resource = resourceService.getById(id);
        if (resource == null) {
            return ResponseEntity.notFound().build();
        }
        if (!resourceAccessSupport.canAccessResource(resource, auth)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }

        try (InputStream inputStream = fileStorageService.downloadByUrl(resource.getUrl())) {
            if (inputStream == null) {
                return ResponseEntity.notFound().build();
            }
            byte[] bytes = inputStream.readAllBytes();
            if (bytes.length > 40 * 1024 * 1024) {
                return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(ApiResponse.error(ApiCode.PAYLOAD_TOO_LARGE, "文件超过 40MB，请下载后查看"));
            }

            String fileName = resource.getFileName() != null ? resource.getFileName() : "resource";
            String extension = extensionOf(fileName, resource.getFileType());
            String contentType;
            byte[] body = bytes;
            switch (extension) {
                case "pdf" -> contentType = MediaType.APPLICATION_PDF_VALUE;
                case "png" -> contentType = "image/png";
                case "jpg", "jpeg" -> contentType = "image/jpeg";
                case "gif" -> contentType = "image/gif";
                case "bmp" -> contentType = "image/bmp";
                case "webp" -> contentType = "image/webp";
                case "mp4" -> contentType = "video/mp4";
                case "webm" -> contentType = "video/webm";
                case "mp3" -> contentType = "audio/mpeg";
                case "wav" -> contentType = "audio/wav";
                case "ogg" -> contentType = "audio/ogg";
                case "docx" -> {
                    body = previewRenderer.renderDocx(bytes, fileName).getBytes(StandardCharsets.UTF_8);
                    contentType = "text/html;charset=UTF-8";
                }
                case "xlsx", "xls" -> {
                    body = previewRenderer.renderWorkbook(bytes, fileName).getBytes(StandardCharsets.UTF_8);
                    contentType = "text/html;charset=UTF-8";
                }
                case "pptx" -> {
                    body = previewRenderer.renderPptx(bytes, fileName).getBytes(StandardCharsets.UTF_8);
                    contentType = "text/html;charset=UTF-8";
                }
                case "txt", "md", "csv", "json", "xml", "log" -> {
                    body = previewRenderer.renderText(bytes, fileName).getBytes(StandardCharsets.UTF_8);
                    contentType = "text/html;charset=UTF-8";
                }
                default -> {
                    return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(ApiResponse.error(ApiCode.BAD_REQUEST,
                                    "该文件格式暂不支持站内预览，请下载后查看"));
                }
            }

            HttpHeaders headers = new HttpHeaders();
            headers.setContentDisposition(ContentDisposition.inline()
                    .filename(sanitizeHeaderValue(fileName), StandardCharsets.UTF_8)
                    .build());
            headers.set("X-Content-Type-Options", "nosniff");
            headers.setCacheControl("no-store");
            resourceService.recordAccess(id, currentUserId(auth), "VIEW");
            return ResponseEntity.ok()
                    .headers(headers)
                    .contentType(MediaType.parseMediaType(contentType))
                    .contentLength(body.length)
                    .body(body);
        } catch (IllegalArgumentException e) {
            log.warn("资源预览解析失败: id={}, file={}", id, resource.getFileName(), e);
            return ResponseEntity.unprocessableEntity()
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ApiResponse.error(ApiCode.BAD_REQUEST, "文件内容无法解析，请下载后查看"));
        } catch (Exception e) {
            log.error("资源预览失败（存储层异常）: id={}", id, e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(ApiResponse.error(ApiCode.INTERNAL_SERVER_ERROR, "资源预览服务暂不可用，请稍后重试"));
        }
    }

    private Long currentUserId(Authentication auth) {
        return auth != null && auth.getPrincipal() instanceof Long userId ? userId : null;
    }

    /**
     * 学生视角资源过滤：班级级资源只对目标教学班在册学生可见；教师/管理员原样返回。
     * 与 {@link ResourceAccessSupport#canAccessResource} 保持同一口径（对象级直链仍会再判一次）。
     */
    private List<Resource> filterForStudent(List<Resource> resources, Long courseId, Authentication auth) {
        if (resources == null || resources.isEmpty() || !resourceAccessSupport.isStudent(auth)
                || resourceAccessSupport.isTeacher(auth) || resourceAccessSupport.isAdmin(auth)) {
            return resources == null ? List.of() : resources;
        }
        Long classId = resourceAccessSupport.studentTeachingClassId(courseId, auth);
        return resources.stream()
                .filter(resource -> resource.getTeachingClassId() == null
                        || Objects.equals(resource.getTeachingClassId(), classId))
                .toList();
    }

    private String extensionOf(String fileName, String fileType) {
        String name = fileName == null ? "" : fileName.trim();
        int dot = name.lastIndexOf('.');
        if (dot >= 0 && dot < name.length() - 1) {
            return name.substring(dot + 1).toLowerCase(Locale.ROOT);
        }
        return fileType == null ? "" : fileType.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 下载资源文件（修复 P1-6：下载必须校验资源访问权限——
     * 管理员按学院作用域；教师仅限本课程；学生必须已选该课程，否则 403）
     */
    @GetMapping("/download/{id}")
    public ResponseEntity<org.springframework.core.io.Resource> downloadResource(@PathVariable Long id,
                                                                                 Authentication auth) {
        Resource resource = resourceService.getById(id);
        if (resource == null) {
            return ResponseEntity.notFound().build();
        }
        if (!resourceAccessSupport.canAccessResource(resource, auth)) {
            return ResponseEntity.status(org.springframework.http.HttpStatus.FORBIDDEN).build();
        }

        try {
            InputStream inputStream = fileStorageService.downloadByUrl(resource.getUrl());
            if (inputStream == null) {
                // 文件在存储层确实不存在：404 语义成立
                return ResponseEntity.notFound().build();
            }
            // 修复 P1-6：文件名中的 CRLF/引号会污染 Content-Disposition 头（头注入），统一清洗
            String safeFileName = sanitizeHeaderValue(resource.getFileName());
            resourceService.recordAccess(id, currentUserId(auth), "DOWNLOAD");
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header("Content-Disposition", "attachment; filename=\"" + safeFileName + "\"")
                    .body(new InputStreamResource(inputStream));
        } catch (Exception e) {
            // 2026-11-19 错误处理收口：存储层/IO 故障返回 500，不得把故障伪装成 404
            // （404 通常不告警而 500 才告警，伪装会误导排障方向）；「资源不存在」已在上游 getById 判空处理
            log.error("下载资源文件失败（存储层异常），返回500: id={}", id, e);
            return ResponseEntity.status(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
    }

    /**
     * 清洗响应头中的文件名：移除 CR/LF 与引号（防 HTTP 头注入）
     */
    private String sanitizeHeaderValue(String value) {
        if (value == null) {
            return "file";
        }
        return value.replaceAll("[\\r\\n\"]", "_");
    }

}

