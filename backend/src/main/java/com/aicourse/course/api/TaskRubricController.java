package com.aicourse.course.api;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.course.api.dto.TaskRubricSaveDTO;
import com.aicourse.course.model.Task;
import com.aicourse.course.model.TaskRubricCriterion;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.domain.TaskRubricService;
import com.aicourse.course.domain.TaskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 任务评分量规接口（L0-05）：教师配置，学生可读。 */
@RestController
@RequestMapping("/tasks/{taskId}/rubric")
@Tag(name = "任务评分量规")
public class TaskRubricController {

    private final TaskService taskService;
    private final TaskRubricService rubricService;
    private final CourseAccessControl accessControl;

    public TaskRubricController(TaskService taskService, TaskRubricService rubricService,
                                CourseAccessControl accessControl) {
        this.taskService = taskService;
        this.rubricService = rubricService;
        this.accessControl = accessControl;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN','STUDENT')")
    @Operation(summary = "读取任务评分量规")
    public ApiResponse<List<TaskRubricCriterion>> list(@PathVariable Long taskId, Authentication auth) {
        Task task = requireTask(taskId);
        accessControl.assertCanReadTask(task, auth);
        return ApiResponse.success(rubricService.listByTask(taskId));
    }

    @PutMapping
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "保存任务评分量规（整表替换，分项合计须等于满分）")
    public ApiResponse<List<TaskRubricCriterion>> save(@PathVariable Long taskId,
                                                       @Valid @RequestBody TaskRubricSaveDTO dto,
                                                       Authentication auth) {
        Task task = requireTask(taskId);
        accessControl.assertCanManageCourseForWrite(task.getCourseId(), auth);
        List<TaskRubricCriterion> criteria = dto.getCriteria() == null
                ? List.of()
                : dto.getCriteria().stream()
                        .map(c -> c == null ? null : toCriterion(c))
                        .toList();
        return ApiResponse.success(rubricService.replace(taskId, task, criteria));
    }

    private TaskRubricCriterion toCriterion(TaskRubricSaveDTO.Criterion source) {
        TaskRubricCriterion target = new TaskRubricCriterion();
        target.setName(source.getName());
        target.setDescription(source.getDescription());
        target.setMaxScore(source.getMaxScore());
        target.setSortOrder(source.getSortOrder());
        return target;
    }

    private Task requireTask(Long taskId) {
        Task task = taskService.getById(taskId);
        if (task == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "任务不存在");
        }
        return task;
    }
}
