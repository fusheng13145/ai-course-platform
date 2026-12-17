package com.aicourse.storage.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.storage.model.Resource;
import com.aicourse.storage.model.ResourceVOs;
import com.aicourse.storage.model.ResourceVersion;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.AdminScopeGuard;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.domain.CourseService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.storage.domain.ResourceVersionService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.storage.api.dto.ResourceVersionCreateDTO;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 资源版本管理控制器
 * 提供版本历史查询、新版本创建、版本回滚及当前版本获取等API
 */
@RestController
@RequestMapping("/resource-versions")
@Tag(name = "资源版本")
public class ResourceVersionController {

    private static final Logger log = LoggerFactory.getLogger(ResourceVersionController.class);

    private final ResourceVersionService resourceVersionService;
    private final ResourceService resourceService;
    private final CourseService courseService;
    private final AdminScopeGuard adminScopeGuard;
    private final CourseAccessControl courseAccessControl;

    public ResourceVersionController(ResourceVersionService resourceVersionService,
                                     ResourceService resourceService,
                                     CourseService courseService,
                                     AdminScopeGuard adminScopeGuard,
                                     CourseAccessControl courseAccessControl) {
        this.resourceVersionService = resourceVersionService;
        this.resourceService = resourceService;
        this.courseService = courseService;
        this.adminScopeGuard = adminScopeGuard;
        this.courseAccessControl = courseAccessControl;
    }

    /**
     * 获取资源的版本历史列表
     * @param resourceId 资源ID
     * @return 版本列表（按版本号降序）
     */
    @GetMapping("/resource/{resourceId}")
    public ApiResponse<List<ResourceVOs.ResourceVersionVO>> getVersionHistory(@PathVariable Long resourceId,
                                                                Authentication auth) {
        assertResourceReadable(resourceId, auth);
        List<ResourceVersion> versions = resourceVersionService.getVersionHistory(resourceId);
        return ApiResponse.success(ResourceVOs.ResourceVersionVO.from(versions));
    }

    /**
     * 创建新版本
     * 权限：教师、管理员
     * @param dto 版本创建请求DTO
     * @return 新创建的版本
     */
    @PostMapping("")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<ResourceVOs.ResourceVersionVO> createNewVersion(@Valid @RequestBody ResourceVersionCreateDTO dto,
                                                         Authentication auth) {
        Long resourceId = dto.getResourceId();
        // 契约修复（2026-09-14）：DTO 的必填字段是 fileUrl（@NotBlank），但控制器原先只读 url，
        // 于是「按 DTO 契约只传 fileUrl」会被判「资源地址不能为空」，而「只传 url」又过不了 @NotBlank
        // —— 两端各自为政。现统一：优先 url，缺失时回退 fileUrl。
        String url = (dto.getUrl() != null && !dto.getUrl().isBlank()) ? dto.getUrl() : dto.getFileUrl();
        String fileName = dto.getFileName();
        String fileType = dto.getFileType();
        String description = dto.getDescription();
        Long fileSize = dto.getFileSize();

        if (resourceId == null) {
            return ApiResponse.error(ApiCode.BAD_REQUEST, "资源ID不能为空");
        }
        if (fileName == null || fileName.isEmpty()) {
            return ApiResponse.error(ApiCode.BAD_REQUEST, "文件名不能为空");
        }
        if (url == null || url.isEmpty()) {
            return ApiResponse.error(ApiCode.BAD_REQUEST, "资源地址不能为空");
        }
        // 归属校验（2026-09-14）：仅资源所属课程的授课教师或管理员可为该资源建版本/回滚
        assertResourceManageable(resourceId, auth);
        // 上传者以**当前登录人**为准，忽略客户端可伪造的 uploaderId
        Long uploaderId = (Long) auth.getPrincipal();

        ResourceVersion version = resourceVersionService.createNewVersion(
                resourceId, fileName, fileType, url, description, uploaderId, fileSize);
        return ApiResponse.success("版本创建成功", ResourceVOs.ResourceVersionVO.from(version));
    }

    /**
     * 回滚到指定版本
     * 权限：教师、管理员
     * @param id 资源ID
     * @param dto 版本创建请求DTO（仅使用versionNumber字段）
     * @return 操作结果
     */
    @PostMapping("/{id}/rollback")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Void> rollbackToVersion(@PathVariable Long id, @Valid @RequestBody ResourceVersionCreateDTO dto,
                                               Authentication auth) {
        Integer versionNumber = dto.getVersionNumber();
        if (versionNumber == null) {
            return ApiResponse.error(ApiCode.BAD_REQUEST, "目标版本号不能为空");
        }
        // 归属校验（2026-09-14）：回滚会改变对外可见的资源内容，须限资源所属课程教师/管理员
        assertResourceManageable(id, auth);
        resourceVersionService.rollbackToVersion(id, versionNumber);
        return ApiResponse.success("回滚成功");
    }

    /**
     * 获取资源当前启用的版本
     * @param resourceId 资源ID
     * @return 当前激活的版本
     */
    @GetMapping("/active/{resourceId}")
    public ApiResponse<ResourceVOs.ResourceVersionVO> getActiveVersion(@PathVariable Long resourceId, Authentication auth) {
        assertResourceReadable(resourceId, auth);
        ResourceVersion activeVersion = resourceVersionService.getActiveVersion(resourceId);
        return ApiResponse.success(ResourceVOs.ResourceVersionVO.from(activeVersion));
    }

    // ===================== 归属校验（内部工具） =====================

    /**
     * 资源归属校验：管理员放行；教师须为资源所属课程的授课教师。
     * 与 ExamPaperAccessControl / SubmissionAccessControl 同一模式（防 IDOR/水平越权）。
     */
    /**
     * 资源读面校验：资源不存在 404；课程资源走课程 ACL（含管理员学院作用域）；
     * 无课程归属的全局资源对登录用户保持可读。
     */
    private void assertResourceReadable(Long resourceId, Authentication auth) {
        Resource resource = resourceService.getById(resourceId);
        if (resource == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "资源不存在");
        }
        if (resource.getCourseId() != null) {
            courseAccessControl.assertCanReadCourse(resource.getCourseId(), auth);
        }
    }

    /**
     * 资源归属校验：校级管理员保持治理写；院系管理员只可操作本院课程资源；
     * 教师须为资源所属课程的授课教师。
     */
    private void assertResourceManageable(Long resourceId, Authentication auth) {
        boolean isAdmin = AccessSupport.isAdmin(auth);
        if (isAdmin && !adminScopeGuard.isCollegeAdmin()) {
            return;
        }
        Resource resource = resourceService.getById(resourceId);
        if (resource == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "资源不存在");
        }
        if (resource.getCourseId() == null) {
            return;
        }
        var course = courseService.getById(resource.getCourseId());
        if (course == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在");
        }
        if (isAdmin) {
            adminScopeGuard.assertCourseAccess(course);
            return;
        }
        Long userId = (Long) auth.getPrincipal();
        if (!userId.equals(course.getTeacherId()) && !courseAccessControl.isCollaborator(course.getId(), userId)) {
            log.warn("[ResourceVersion] 越权尝试：resourceId={}, userId={}, courseId={}, teacherId={}",
                    resourceId, userId, course.getId(), course.getTeacherId());
            throw new BusinessException(ApiCode.FORBIDDEN, "无权操作其他教师课程的资源版本");
        }
    }
}

