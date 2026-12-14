package com.aicourse.assessment.api;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.assessment.model.command.GroupTaskGradeDTO;
import com.aicourse.assessment.model.command.GroupTaskSaveDTO;
import com.aicourse.assessment.model.command.GroupTaskSubmissionDTO;
import com.aicourse.assessment.domain.GroupTaskService;
import com.aicourse.assessment.model.GroupTaskVOs;
import io.swagger.v3.oas.annotations.Operation;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.aicourse.course.model.TaskVO;
import java.util.List;

/** 分组任务（V61）：教师发布任务、按组评分；学生以小组为单位提交。 */
@Tag(name = "分组任务")
@RestController
@RequestMapping("/courses/{courseId}/group-tasks")
public class GroupTaskController {

    private final GroupTaskService groupTaskService;

    public GroupTaskController(GroupTaskService groupTaskService) {
        this.groupTaskService = groupTaskService;
    }

    @GetMapping("/manage")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "教师分组任务列表", description = "含分组数、已提交数、已评分数")
    public ApiResponse<List<GroupTaskVOs.TaskVO>> listForTeacher(@PathVariable Long courseId,
                                                                 Authentication auth) {
        return ApiResponse.success(groupTaskService.listForTeacher(courseId, auth));
    }

    @PostMapping
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "新建分组任务草稿")
    public ApiResponse<GroupTaskVOs.TaskVO> create(@PathVariable Long courseId,
                                                   @Valid @RequestBody GroupTaskSaveDTO body,
                                                   Authentication auth) {
        return ApiResponse.success("分组任务已创建", groupTaskService.create(courseId, body, auth));
    }

    @PutMapping("/{taskId}")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "修改分组任务草稿")
    public ApiResponse<GroupTaskVOs.TaskVO> update(@PathVariable Long courseId,
                                                   @PathVariable Long taskId,
                                                   @Valid @RequestBody GroupTaskSaveDTO body,
                                                   Authentication auth) {
        return ApiResponse.success("分组任务已更新", groupTaskService.update(courseId, taskId, body, auth));
    }

    @DeleteMapping("/{taskId}")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "删除分组任务草稿")
    public ApiResponse<Void> delete(@PathVariable Long courseId, @PathVariable Long taskId,
                                    Authentication auth) {
        groupTaskService.delete(courseId, taskId, auth);
        return ApiResponse.success("分组任务已删除", null);
    }

    @PostMapping("/{taskId}/publish")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "发布分组任务", description = "发布后给课程在读学生发站内通知")
    public ApiResponse<GroupTaskVOs.TaskVO> publish(@PathVariable Long courseId,
                                                    @PathVariable Long taskId,
                                                    Authentication auth) {
        return ApiResponse.success("分组任务已发布", groupTaskService.publish(courseId, taskId, auth));
    }

    @PostMapping("/{taskId}/close")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "结束分组任务")
    public ApiResponse<GroupTaskVOs.TaskVO> close(@PathVariable Long courseId,
                                                  @PathVariable Long taskId,
                                                  Authentication auth) {
        return ApiResponse.success("分组任务已结束", groupTaskService.close(courseId, taskId, auth));
    }

    @GetMapping("/{taskId}/board")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "分组任务看板", description = "所有分组及各自提交/评分状态")
    public ApiResponse<GroupTaskVOs.BoardVO> board(@PathVariable Long courseId,
                                                   @PathVariable Long taskId,
                                                   Authentication auth) {
        return ApiResponse.success(groupTaskService.board(courseId, taskId, auth));
    }

    @PutMapping("/{taskId}/submissions/{submissionId}/grade")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "给分组提交评分")
    public ApiResponse<GroupTaskVOs.GroupSubmissionVO> grade(@PathVariable Long courseId,
                                                             @PathVariable Long taskId,
                                                             @PathVariable Long submissionId,
                                                             @Valid @RequestBody GroupTaskGradeDTO body,
                                                             Authentication auth) {
        return ApiResponse.success("评分已保存",
                groupTaskService.grade(courseId, taskId, submissionId, body, auth));
    }

    @GetMapping
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "学生分组任务列表", description = "只返回已发布/已结束任务，并带自己小组的提交状态")
    public ApiResponse<List<GroupTaskVOs.StudentTaskVO>> listForStudent(@PathVariable Long courseId,
                                                                        Authentication auth) {
        return ApiResponse.success(groupTaskService.listForStudent(courseId, studentId(auth), auth));
    }

    @GetMapping("/{taskId}")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "学生分组任务详情")
    public ApiResponse<GroupTaskVOs.StudentTaskVO> detailForStudent(@PathVariable Long courseId,
                                                                    @PathVariable Long taskId,
                                                                    Authentication auth) {
        return ApiResponse.success(
                groupTaskService.detailForStudent(courseId, taskId, studentId(auth), auth));
    }

    @PutMapping("/{taskId}/submission/draft")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "保存分组任务草稿")
    public ApiResponse<GroupTaskVOs.StudentTaskVO> saveDraft(@PathVariable Long courseId,
                                                             @PathVariable Long taskId,
                                                             @Valid @RequestBody GroupTaskSubmissionDTO body,
                                                             Authentication auth) {
        return ApiResponse.success("草稿已保存",
                groupTaskService.saveDraft(courseId, taskId, body, studentId(auth), auth));
    }

    @PostMapping("/{taskId}/submission")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "提交分组任务")
    public ApiResponse<GroupTaskVOs.StudentTaskVO> submit(@PathVariable Long courseId,
                                                          @PathVariable Long taskId,
                                                          @Valid @RequestBody GroupTaskSubmissionDTO body,
                                                          Authentication auth) {
        return ApiResponse.success("分组任务已提交",
                groupTaskService.submit(courseId, taskId, body, studentId(auth), auth));
    }

    private Long studentId(Authentication auth) {
        return auth != null && auth.getPrincipal() instanceof Long id ? id : null;
    }
}
