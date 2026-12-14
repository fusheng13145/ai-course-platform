package com.aicourse.learning.api;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.course.model.command.ChapterAnnotationSaveDTO;
import com.aicourse.course.model.command.ChapterItemProgressDTO;
import com.aicourse.course.model.command.ChapterQuizSubmitDTO;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.course.domain.chapter.ChapterLearningService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 学生章节学习接口控制器（V46）
 * 基础路径：/api/student（与既有 StudentLearningController 共享 /student 前缀，端点互补）
 *
 * <p>本控制器是学生端<b>唯一的章节任务点</b>入口（图文 / 视频 / 文档 / 章节测验 / 作业），
 * 完成态落 {@code chapter_item_progress}（V47 起唯一完成态真相源）。原先按作业计的那套
 * {@code /student/courses/{id}/tasks/{taskId}/**} 端点已随 V47 一并下线，避免对外出现两套完成度口径。
 * 所有写端点都要求已审批选课（见各协作者的访问判定）。</p>
 */
@RestController
@RequestMapping("/student")
@PreAuthorize("hasRole('STUDENT')")
@Tag(name = "学生章节学习")
public class StudentChapterLearningController {

    private final ChapterLearningService learningService;

    public StudentChapterLearningController(ChapterLearningService learningService) {
        this.learningService = learningService;
    }

    /** 课程章节大纲：已发布章节 + 可见任务点 + 本人完成态 + 已完成任务点 x/y */
    @GetMapping("/courses/{courseId}/outline")
    public ApiResponse<Map<String, Object>> outline(@PathVariable Long courseId, Authentication auth) {
        Long userId = AccessSupport.requirePrincipalId(auth);
        learningService.assertStudentReadable(userId, courseId);
        learningService.reconcile(courseId);
        return ApiResponse.success(learningService.studentOutline(userId, courseId));
    }

    /** 学习进度上报：视频心跳（播放位置 / 总时长 / 是否播完）或图文 / 文档停留时长 */
    @PostMapping("/courses/{courseId}/items/{itemId}/progress")
    public ApiResponse<Map<String, Object>> reportProgress(@PathVariable Long courseId,
                                                            @PathVariable Long itemId,
                                                            @Valid @RequestBody ChapterItemProgressDTO dto,
                                                            Authentication auth) {
        return ApiResponse.success(learningService.reportProgress(
                AccessSupport.requirePrincipalId(auth), courseId, itemId, dto));
    }

    /** 章节测验取题（不含答案）与作答概况 */
    @GetMapping("/courses/{courseId}/items/{itemId}/quiz")
    public ApiResponse<Map<String, Object>> quiz(@PathVariable Long courseId,
                                                 @PathVariable Long itemId,
                                                 Authentication auth) {
        return ApiResponse.success(learningService.getQuiz(
                AccessSupport.requirePrincipalId(auth), courseId, itemId));
    }

    /** 章节测验提交判分 */
    @PostMapping("/courses/{courseId}/items/{itemId}/quiz-submit")
    public ApiResponse<Map<String, Object>> submitQuiz(@PathVariable Long courseId,
                                                       @PathVariable Long itemId,
                                                       @Valid @RequestBody ChapterQuizSubmitDTO dto,
                                                       Authentication auth) {
        return ApiResponse.success(learningService.submitQuiz(
                AccessSupport.requirePrincipalId(auth), courseId, itemId, dto));
    }

    /** 回看某一次作答（含判分明细与正确答案） */
    @GetMapping("/courses/{courseId}/items/{itemId}/quiz/attempts/{attemptId}")
    public ApiResponse<Map<String, Object>> quizAttempt(@PathVariable Long courseId,
                                                        @PathVariable Long itemId,
                                                        @PathVariable Long attemptId,
                                                        Authentication auth) {
        return ApiResponse.success(learningService.getQuizAttempt(
                AccessSupport.requirePrincipalId(auth), courseId, itemId, attemptId));
    }

    /** 本章标注列表 */
    @GetMapping("/courses/{courseId}/chapters/{chapterId}/annotations")
    public ApiResponse<List<Map<String, Object>>> annotations(@PathVariable Long courseId,
                                                              @PathVariable Long chapterId,
                                                              Authentication auth) {
        return ApiResponse.success(learningService.listAnnotations(
                AccessSupport.requirePrincipalId(auth), courseId, chapterId));
    }

    /** 新建标注（仅图文任务点） */
    @PostMapping("/courses/{courseId}/items/{itemId}/annotations")
    public ApiResponse<Map<String, Object>> addAnnotation(@PathVariable Long courseId,
                                                          @PathVariable Long itemId,
                                                          @Valid @RequestBody ChapterAnnotationSaveDTO dto,
                                                          Authentication auth) {
        return ApiResponse.success("标注已保存", learningService.addAnnotation(
                AccessSupport.requirePrincipalId(auth), courseId, itemId, dto));
    }

    /** 删除本人的标注 */
    @DeleteMapping("/courses/{courseId}/annotations/{annotationId}")
    public ApiResponse<Void> deleteAnnotation(@PathVariable Long courseId,
                                              @PathVariable Long annotationId,
                                              Authentication auth) {
        learningService.deleteAnnotation(AccessSupport.requirePrincipalId(auth), annotationId);
        return ApiResponse.success("标注已删除", null);
    }
}
