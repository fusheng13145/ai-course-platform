package com.aicourse.controller;

import com.aicourse.common.ApiCode;
import com.aicourse.common.ApiResponse;
import com.aicourse.dto.ChapterItemReorderDTO;
import com.aicourse.dto.ChapterItemSaveDTO;
import com.aicourse.entity.CourseChapter;
import com.aicourse.exception.BusinessException;
import com.aicourse.security.AccessSupport;
import com.aicourse.security.CourseAccessControl;
import com.aicourse.service.ChapterLearningService;
import com.aicourse.service.CourseChapterService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 章节任务点接口控制器（V46）
 *
 * <p>读端点按角色分流：教师 / 管理员取全量并附班级完成人数；学生只取已发布章节里的可见任务点并附本人进度。
 * 每个读端点先对账再读取——对账把资料库 / 作业页 / 导入写入的旧章节绑定补齐为任务点，
 * 在独立事务里提交，不落在本控制器的只读事务内。</p>
 */
@RestController
@Tag(name = "章节任务点")
public class ChapterItemController {

    private final ChapterLearningService learningService;
    private final CourseChapterService chapterService;
    private final CourseAccessControl courseAccessControl;

    public ChapterItemController(ChapterLearningService learningService,
                                 CourseChapterService chapterService,
                                 CourseAccessControl courseAccessControl) {
        this.learningService = learningService;
        this.chapterService = chapterService;
        this.courseAccessControl = courseAccessControl;
    }

    /**
     * 教师 / 管理员视角的课程章节大纲（含任务点与完成人数）。
     * @param courseId 课程ID
     * @return 大纲
     */
    @GetMapping("/chapters/course/{courseId}/outline")
    public ApiResponse<Map<String, Object>> teacherOutline(@PathVariable Long courseId, Authentication auth) {
        courseAccessControl.assertCanManageCourse(courseId, auth);
        learningService.reconcile(courseId);
        return ApiResponse.success(learningService.teacherOutline(courseId));
    }

    /**
     * 章节学习页数据：本章任务点 + 上一节 / 下一节。
     * 学生须已选课或课程仍开放，且章节已发布；教师 / 管理员须对课程有读权限。
     * @param chapterId 章节ID
     * @return 章节任务点
     */
    @GetMapping("/chapters/{chapterId}/items")
    public ApiResponse<Map<String, Object>> chapterItems(@PathVariable Long chapterId, Authentication auth) {
        CourseChapter chapter = requireChapter(chapterId);
        learningService.reconcile(chapter.getCourseId());
        if (courseAccessControl.isStudent(auth)) {
            Long userId = AccessSupport.requirePrincipalId(auth);
            learningService.assertStudentReadable(userId, chapter.getCourseId());
            if (!Boolean.TRUE.equals(chapter.getIsPublished())) {
                throw new BusinessException(ApiCode.FORBIDDEN, "章节尚未发布，无权查看");
            }
            return ApiResponse.success(learningService.chapterItems(chapterId, true, userId));
        }
        courseAccessControl.assertCanReadCourse(chapter.getCourseId(), auth);
        return ApiResponse.success(learningService.chapterItems(chapterId, false, null));
    }

    /**
     * 新增任务点（教师权限；管理员为只读矩阵）
     * @param chapterId 章节ID
     * @param dto 任务点入参
     * @return 新增后的任务点
     */
    @PostMapping("/chapters/{chapterId}/items")
    @PreAuthorize("hasRole('TEACHER')")  // WP9 管理员只读矩阵：教学写面不含 ADMIN
    public ApiResponse<Map<String, Object>> createItem(@PathVariable Long chapterId,
                                                       @Valid @RequestBody ChapterItemSaveDTO dto,
                                                       Authentication auth) {
        return ApiResponse.success("创建成功", learningService.createItem(chapterId, dto, auth));
    }

    /**
     * 修改任务点（类型不可更改）
     * @param itemId 任务点ID
     * @param dto 任务点入参
     * @return 更新后的任务点
     */
    @PutMapping("/chapters/items/{itemId}")
    @PreAuthorize("hasRole('TEACHER')")  // WP9 管理员只读矩阵：教学写面不含 ADMIN
    public ApiResponse<Map<String, Object>> updateItem(@PathVariable Long itemId,
                                                       @Valid @RequestBody ChapterItemSaveDTO dto,
                                                       Authentication auth) {
        return ApiResponse.success("更新成功", learningService.updateItem(itemId, dto, auth));
    }

    /**
     * 删除任务点；引用型任务点同时解除资料 / 作业的章节归属
     * @param itemId 任务点ID
     * @return 操作结果
     */
    @DeleteMapping("/chapters/items/{itemId}")
    @PreAuthorize("hasRole('TEACHER')")  // WP9 管理员只读矩阵：教学写面不含 ADMIN
    public ApiResponse<Void> deleteItem(@PathVariable Long itemId, Authentication auth) {
        learningService.deleteItem(itemId, auth);
        return ApiResponse.success("删除成功", null);
    }

    /**
     * 章节内任务点排序
     * @param chapterId 章节ID
     * @param dto orderList: [{id, orderIndex}]
     * @return 操作结果
     */
    @PutMapping("/chapters/{chapterId}/items/reorder")
    @PreAuthorize("hasRole('TEACHER')")  // WP9 管理员只读矩阵：教学写面不含 ADMIN
    public ApiResponse<Void> reorderItems(@PathVariable Long chapterId,
                                          @Valid @RequestBody ChapterItemReorderDTO dto,
                                          Authentication auth) {
        learningService.reorderItems(chapterId, dto, auth);
        return ApiResponse.success("排序更新成功", null);
    }

    private CourseChapter requireChapter(Long chapterId) {
        CourseChapter chapter = chapterId == null ? null : chapterService.getById(chapterId);
        if (chapter == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "章节不存在");
        }
        return chapter;
    }
}
