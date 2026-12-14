package com.aicourse.storage.api;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.storage.api.dto.ResourceChapterDTO;
import com.aicourse.storage.api.dto.ResourceLifecycleDTO;
import com.aicourse.storage.api.dto.ResourceTeachingClassDTO;
import com.aicourse.storage.api.dto.ResourceVisibilityDTO;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.storage.model.Resource;
import com.aicourse.enrollment.model.TeachingClass;
import com.aicourse.shared.security.ResourceAccessSupport;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.storage.domain.FileStorageService;
import com.aicourse.storage.domain.ResourceLifecycleService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.enrollment.domain.TeachingClassService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 课程资源变更控制器
 * 提供资源可见性切换与删除两条教师写入口
 */
@RestController
@RequestMapping("/resources")
@Tag(name = "教学资源")
public class ResourceMutationController {

    private static final Logger log = LoggerFactory.getLogger(ResourceMutationController.class);

    private final ResourceService resourceService;
    private final ResourceAccessSupport resourceAccessSupport;
    private final FileStorageService fileStorageService;
    private final CourseChapterService courseChapterService;
    private final ResourceLifecycleService resourceLifecycleService;
    private final TeachingClassService teachingClassService;

    public ResourceMutationController(ResourceService resourceService,
                                      ResourceAccessSupport resourceAccessSupport,
                                      FileStorageService fileStorageService,
                                      CourseChapterService courseChapterService,
                                      ResourceLifecycleService resourceLifecycleService,
                                      TeachingClassService teachingClassService) {
        this.resourceService = resourceService;
        this.resourceAccessSupport = resourceAccessSupport;
        this.fileStorageService = fileStorageService;
        this.courseChapterService = courseChapterService;
        this.resourceLifecycleService = resourceLifecycleService;
        this.teachingClassService = teachingClassService;
    }

    /**
     * 资源可见性切换
     * @param id 资源ID
     * @param params 请求参数（包含 visibleToAll）
     * @return 操作结果
     */
    @PatchMapping("/{id}/visibility")
    @PreAuthorize("hasRole('TEACHER')")  // WP9 管理员只读矩阵：教学写面不含 ADMIN
    public ApiResponse<Void> toggleVisibility(@PathVariable Long id,
                                              @Valid @RequestBody ResourceVisibilityDTO params,
                                              Authentication auth) {
        Resource resource = resourceService.getById(id);
        if (resource == null) {
            return ApiResponse.error(ApiCode.NOT_FOUND, "资源不存在");
        }
        if (!resourceAccessSupport.canAccessResource(resource, auth)) {
            return ApiResponse.error(ApiCode.FORBIDDEN, "无权操作该课程资源");
        }
        resourceService.toggleVisibility(id, params.getVisibleToAll());
        return ApiResponse.success("可见性切换成功");
    }

    /**
     * 资源语料生命周期变更（PUBLISH / ARCHIVE / OFFLINE）。
     *
     * <p>与内容审核分离：本端点只改 lifecycle_status。状态落库后立即重建课程知识库，
     * 并返回 stale/missing 复查结果，教师无需再手工点“重建知识库”。</p>
     */
    @PatchMapping("/{id}/lifecycle")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> changeLifecycle(@PathVariable Long id,
                                                             @Valid @RequestBody ResourceLifecycleDTO params,
                                                             Authentication auth) {
        Resource resource = resourceService.getById(id);
        if (resource == null) {
            return ApiResponse.error(ApiCode.NOT_FOUND, "资源不存在");
        }
        if (!resourceAccessSupport.canAccessResource(resource, auth)) {
            return ApiResponse.error(ApiCode.FORBIDDEN, "无权操作该课程资源");
        }
        return ApiResponse.success("生命周期已更新",
                resourceLifecycleService.transition(id, params.getAction(), params.getReason(),
                        (Long) auth.getPrincipal()));
    }

    /**
     * 调整资源归属章节。chapterId 为空表示解除归属；非空时必须属于资源所在课程。
     */
    @PatchMapping("/{id}/chapter")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Void> bindChapter(@PathVariable Long id,
                                         @RequestBody ResourceChapterDTO params,
                                         Authentication auth) {
        Resource resource = resourceService.getById(id);
        if (resource == null) {
            return ApiResponse.error(ApiCode.NOT_FOUND, "资源不存在");
        }
        if (!resourceAccessSupport.canAccessResource(resource, auth)) {
            return ApiResponse.error(ApiCode.FORBIDDEN, "无权操作该课程资源");
        }
        Long chapterId = params == null ? null : params.getChapterId();
        if (chapterId != null) {
            CourseChapter chapter = courseChapterService.getById(chapterId);
            if (chapter == null || !resource.getCourseId().equals(chapter.getCourseId())) {
                return ApiResponse.error(ApiCode.BAD_REQUEST, "章节不属于该课程");
            }
        }
        resource.setChapterId(chapterId);
        resourceService.updateById(resource);
        // 章节绑定决定资源是否进入候选（未发布章节会被排除），落库后同步一次索引。
        try {
            resourceLifecycleService.reconcile(resource.getCourseId());
        } catch (RuntimeException e) {
            log.warn("资源章节归属变更后语料同步失败: id={}, courseId={}, reason={}",
                    id, resource.getCourseId(), e.getMessage());
        }
        return ApiResponse.success("章节归属已更新");
    }

    /**
     * 设置资源班级可见范围。
     *
     * <p>{@code teachingClassId=null} 表示课程全体学生可见；非空时必须属于资源所在课程
     * 且为 ACTIVE 教学班。改完后重建课程知识库，确保 RAG 候选集与数据库同步。</p>
     */
    @PatchMapping("/{id}/teaching-class")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Void> bindTeachingClass(@PathVariable Long id,
                                               @RequestBody ResourceTeachingClassDTO params,
                                               Authentication auth) {
        Resource resource = resourceService.getById(id);
        if (resource == null) {
            return ApiResponse.error(ApiCode.NOT_FOUND, "资源不存在");
        }
        if (!resourceAccessSupport.canAccessResource(resource, auth)) {
            return ApiResponse.error(ApiCode.FORBIDDEN, "无权操作该课程资源");
        }
        Long teachingClassId = params == null ? null : params.getTeachingClassId();
        if (teachingClassId != null) {
            TeachingClass teachingClass = teachingClassService.getById(teachingClassId);
            if (teachingClass == null || !resource.getCourseId().equals(teachingClass.getCourseId())) {
                return ApiResponse.error(ApiCode.BAD_REQUEST, "教学班不属于该课程");
            }
            if (!"ACTIVE".equals(teachingClass.getStatus())) {
                return ApiResponse.error(ApiCode.BAD_REQUEST, "只能绑定启用中的教学班");
            }
        }
        resource.setTeachingClassId(teachingClassId);
        resourceService.updateById(resource);
        // 班级范围变化会改变学生候选集；失败不阻断资源设置，但必须留日志供教师重建。
        try {
            resourceLifecycleService.reconcile(resource.getCourseId());
        } catch (RuntimeException e) {
            log.warn("资源班级范围变更后语料同步失败: id={}, courseId={}, reason={}",
                    id, resource.getCourseId(), e.getMessage());
        }
        return ApiResponse.success("班级可见范围已更新");
    }

    /**
     * 手动重建课程语料并复查。
     *
     * <p>上传接口只落库，不阻塞在索引构建上；教师可在资源中心批量上传后点一次
     * “同步知识库”，把新增资源送入 RAG 候选集，并拿到 stale/missing 复查结果。</p>
     */
    @PostMapping("/course/{courseId}/rebuild-corpus")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> rebuildCourseCorpus(@PathVariable Long courseId,
                                                                Authentication auth) {
        if (!resourceAccessSupport.canAccessCourse(courseId, auth)) {
            return ApiResponse.error(ApiCode.FORBIDDEN, "无权同步该课程知识库");
        }
        Map<String, Object> result = resourceLifecycleService.reconcile(courseId);
        return ApiResponse.success("知识库同步完成", result);
    }

    /**
     * 删除资源
     * 权限：教师、管理员（修复 P1-6：教师仅能删除本课程资源）
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('TEACHER')")  // WP9 管理员只读矩阵：教学写面不含 ADMIN
    public ApiResponse<Void> deleteResource(@PathVariable Long id, Authentication auth) {
        Resource resource = resourceService.getById(id);
        if (resource == null) {
            return ApiResponse.error(ApiCode.NOT_FOUND, "资源不存在");
        }
        if (!resourceAccessSupport.canAccessResource(resource, auth)) {
            return ApiResponse.error(ApiCode.FORBIDDEN, "无权删除该课程资源");
        }

        // 先删库行再删物理文件：库行删除失败时文件仍在，可人工恢复；反过来会留下不可达的孤儿库行。
        resourceService.removeById(id);
        boolean fileDeleted = fileStorageService.deleteByUrl(resource.getUrl());
        if (!fileDeleted) {
            // 文件已不存在或路径非法不阻断主流程，但留日志供清理任务核对。
            log.warn("资源文件未删除（可能已不存在）: id={}, url={}", id, resource.getUrl());
        }
        // SC-05b：删除后立即重建课程语料并复查，避免已删资源仍留在共享索引。
        Map<String, Object> sync = resourceLifecycleService.reconcile(resource.getCourseId());
        if (sync != null) {
            log.info("资源删除后语料同步: id={}, courseId={}, ragSync={}, stale={}",
                    id, resource.getCourseId(), sync.get("ragSync"), sync.get("stale"));
        } else {
            log.warn("资源删除后语料同步未返回结果: id={}, courseId={}", id, resource.getCourseId());
        }
        return ApiResponse.success("资源删除成功", null);
    }
}
