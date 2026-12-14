package com.aicourse.course.api;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.course.model.command.ChapterItemReorderDTO;
import com.aicourse.course.model.command.ChapterItemSaveDTO;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.domain.chapter.ChapterLearningService;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.course.model.ChapterItemCompletionDetailVO;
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
import org.springframework.web.bind.annotation.RequestParam;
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

    /**
     * 任务点完成明细（教师 / 管理员；归档后仍可查看）。
     *
     * <p>名单只含在读（is_active=1 且审批通过）学生；没有进度行的人状态为 NOT_STARTED，
     * 有效秒 0、时间为空，不用 0 冒充完成。{@code status} 只筛名单行，汇总数字仍是全班口径。</p>
     *
     * @param itemId 任务点ID
     * @param status 空 / ALL / COMPLETED / IN_PROGRESS / NOT_STARTED
     * @return 名单与汇总
     */
    @GetMapping("/chapter-items/{itemId}/completion-detail")
    public ApiResponse<ChapterItemCompletionDetailVO> completionDetail(
            @PathVariable Long itemId,
            @RequestParam(required = false) String status,
            Authentication auth) {
        return ApiResponse.success(learningService.completionDetail(itemId, status, auth));
    }

    /**
     * 导出任务点完成明细 CSV（UTF-8 带 BOM，Excel 直接打开不乱码）。
     *
     * <p>列：学号、姓名、状态、有效秒、最近学习时间、完成时间。筛选条件与明细接口一致。</p>
     *
     * @param itemId 任务点ID
     * @param status 空 / ALL / COMPLETED / IN_PROGRESS / NOT_STARTED
     * @return CSV 文件
     */
    @GetMapping("/chapter-items/{itemId}/completion-detail/export")
    public org.springframework.http.ResponseEntity<byte[]> exportCompletionDetail(
            @PathVariable Long itemId,
            @RequestParam(required = false) String status,
            Authentication auth) {
        ChapterItemCompletionDetailVO detail = learningService.completionDetail(itemId, status, auth);
        StringBuilder csv = new StringBuilder("\uFEFF");
        csv.append("学号,姓名,状态,有效秒,最近学习时间,完成时间\n");
        for (ChapterItemCompletionDetailVO.Row row : detail.rows()) {
            csv.append(csvCell(row.studentNo())).append(',')
                    .append(csvCell(row.name())).append(',')
                    .append(statusLabel(row.status())).append(',')
                    .append(row.effectiveSeconds()).append(',')
                    .append(timeText(row.lastActiveAt())).append(',')
                    .append(timeText(row.completedAt())).append('\n');
        }
        String fileName = "任务点-" + itemId + "-完成明细.csv";
        String encoded = java.net.URLEncoder.encode(fileName, java.nio.charset.StandardCharsets.UTF_8)
                .replace("+", "%20");
        return org.springframework.http.ResponseEntity.ok()
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename*=UTF-8''" + encoded)
                .contentType(org.springframework.http.MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private String statusLabel(String status) {
        return switch (status) {
            case ChapterItemCompletionDetailVO.STATUS_COMPLETED -> "已完成";
            case ChapterItemCompletionDetailVO.STATUS_IN_PROGRESS -> "进行中";
            default -> "未开始";
        };
    }

    private String timeText(java.time.LocalDateTime time) {
        return time == null ? "" : time.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    private String csvCell(String value) {
        if (value == null) {
            return "";
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private CourseChapter requireChapter(Long chapterId) {
        CourseChapter chapter = chapterId == null ? null : chapterService.getById(chapterId);
        if (chapter == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "章节不存在");
        }
        return chapter;
    }
}
