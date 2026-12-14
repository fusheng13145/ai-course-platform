package com.aicourse.course.application;

import com.aicourse.assessment.domain.submission.AssignmentQuestionComponent;
import com.aicourse.shared.security.ActivityVisibility;
import com.aicourse.learning.model.ActivityTargetsPayload;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.PageSupport;
import com.aicourse.shared.web.PagedResponse;
import com.aicourse.assessment.model.constant.SubmissionStatus;
import com.aicourse.learning.api.dto.ActivityTargetDTO;
import com.aicourse.course.api.dto.TaskSaveDTO;
import com.aicourse.course.model.Course;
import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.ActivityVisibilityGuard;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.learning.domain.ActivityTargetService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.shared.web.LenientDateTimeParser;
import com.aicourse.analytics.model.PendingGradingItemVO;
import com.aicourse.course.model.TaskCompletionStatsVO;
import com.aicourse.course.model.TaskVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 作业任务应用服务（3E-04A）。
 *
 * <p>把原先散在 {@code TaskController} 里的编排收拢到一处。改造前有 8 个端点重复写
 * 「取任务 → 判空 404 → 判课程管理权」这两步，其中任何一个端点漏写一步就是一个越权口子；
 * 现在统一走 {@link #requireManageableTask}。</p>
 *
 * <p>四条既有口径原样保留（迁移时逐条核对，不做「顺手优化」）：</p>
 * <ol>
 *   <li><b>任务创建</b>：{@code creatorId} 取登录身份、{@code status} 固定 DRAFT、
 *       {@code isPublished} 缺省 false——否则创建即可自标已发布，绕过 /publish 状态机与通知。</li>
 *   <li><b>任务更新</b>：{@code courseId} 沿用原任务课程，不接受请求值（防跨课程搬运）；
 *       未触达目标教学班时<strong>不重算 visibility、不重写目标表</strong>。</li>
 *   <li><b>发布</b>：管理员治理只读，不代教师发布（WP6）。</li>
 *   <li><b>截止日期</b>：{@code newDueDate} 走 {@link LenientDateTimeParser}，与全局反序列化同口径
 *       ——B-13 ⑨ 修的就是「同一控制器内 dueDate 宽松、newDueDate 只认 ISO-8601」的不一致。</li>
 * </ol>
 */
@Service
public class TaskApplicationService {

    private final TaskService taskService;
    private final CourseAccessControl courseAccessControl;
    private final ActivityVisibilityGuard activityVisibilityGuard;
    private final ActivityTargetService activityTargetService;
    private final SubmissionService submissionService;
    private final CourseService courseService;
    /** 题目化作业协作者：取题（不含答案）与判分。 */
    private final com.aicourse.assessment.domain.submission.AssignmentQuestionComponent assignmentQuestion;
    /** 题库查询（教师布置作业时校验挂题归属与启用状态）。 */
    private final QuestionService questionService;

    public TaskApplicationService(TaskService taskService,
                                  CourseAccessControl courseAccessControl,
                                  ActivityVisibilityGuard activityVisibilityGuard,
                                  ActivityTargetService activityTargetService,
                                  SubmissionService submissionService,
                                  CourseService courseService,
                                  com.aicourse.assessment.domain.submission.AssignmentQuestionComponent assignmentQuestion,
                                  QuestionService questionService) {
        this.taskService = taskService;
        this.courseAccessControl = courseAccessControl;
        this.activityVisibilityGuard = activityVisibilityGuard;
        this.activityTargetService = activityTargetService;
        this.submissionService = submissionService;
        this.courseService = courseService;
        this.assignmentQuestion = assignmentQuestion;
        this.questionService = questionService;
    }

    // ===================== 查询 =====================

    /** 分页查询任务：学生只见 PUBLISHED，教学班可见范围由守卫追加条件。 */
    public PagedResponse<TaskVO> listByParams(long page, long size, Long courseId, Long teachingClassId,
                                              Authentication auth) {
        if (courseId != null) {
            courseAccessControl.assertCanReadCourse(courseId, auth);
        }
        LambdaQueryWrapper<Task> queryWrapper = new LambdaQueryWrapper<Task>()
                .eq(courseId != null, Task::getCourseId, courseId)
                .eq(courseAccessControl.isStudent(auth), Task::getStatus, "PUBLISHED");
        activityVisibilityGuard.applyTaskScope(queryWrapper, auth, teachingClassId);
        return PageSupport.toPage(taskService.page(Page.of(page, size), queryWrapper), TaskVO::from);
    }

    /** 按课程分页查询任务。 */
    public PagedResponse<TaskVO> listByCourse(Long courseId, long page, long size, Long teachingClassId,
                                              Authentication auth) {
        courseAccessControl.assertCanReadCourse(courseId, auth);
        LambdaQueryWrapper<Task> queryWrapper = new LambdaQueryWrapper<Task>()
                .eq(Task::getCourseId, courseId)
                .eq(courseAccessControl.isStudent(auth), Task::getStatus, "PUBLISHED");
        activityVisibilityGuard.applyTaskScope(queryWrapper, auth, teachingClassId);
        return PageSupport.toPage(taskService.page(Page.of(page, size), queryWrapper), TaskVO::from);
    }

    /** 任务详情（按可见性判定，学生可达）。 */
    public TaskVO detail(Long id, Authentication auth) {
        Task task = taskService.getById(id);
        activityVisibilityGuard.assertVisibleTask(task, auth);
        return TaskVO.from(task);
    }

    /**
     * 作业题目（题目化作业用）：题面、选项、分值、题型；<b>不含正确答案与解析</b>。
     *
     * <p>与章节测验取题同口径：答案只在提交判分后才给（答错才给正确答案与解析）。</p>
     */
    public List<Map<String, Object>> questions(Long id, Authentication auth) {
        Task task = taskService.getById(id);
        activityVisibilityGuard.assertVisibleTask(task, auth);
        return assignmentQuestion.questionsForStudent(task);
    }

    /** 待批阅任务列表（教师身份维度）。 */
    public List<TaskVO> pendingGrading(Authentication auth) {
        Long teacherId = (Long) auth.getPrincipal();
        List<Task> tasks = taskService.getPendingGradingTasks(teacherId);
        return tasks.stream().map(TaskVO::from).toList();
    }

    /** 任务完成率统计。 */
    public TaskCompletionStatsVO completionStats(Long id, Authentication auth) {
        Task existing = requireManageableTask(id, auth);
        return taskService.getTaskCompletionStats(existing.getId());
    }

    /**
     * 待批阅汇总（F-02）：按课程分组的「哪个任务还压着几份没批」。
     *
     * <p>与 {@link #pendingGrading} 的分工：那边回答「哪些任务有待批」（用于工作台卡片），
     * 这边回答「各多少份、属于哪门课」（用于待批阅汇总页）。汇总页要给行做分组标题、
     * 要给卡片报总数，前端拿旧口径只能对每个任务再发一次 Count，任务一多就是 N+1。</p>
     *
     * <p>计数走一条 group by，课程名一次 listByIds，两次查询封顶；口径与
     * {@code TaskServiceImpl#getPendingGradingTasks} 保持一致（SUBMITTED / RESUBMITTED 才算待批）。</p>
     */
    public List<PendingGradingItemVO> pendingGradingSummary(Authentication auth) {
        Long teacherId = (Long) auth.getPrincipal();
        List<Task> published = taskService.list(new LambdaQueryWrapper<Task>()
                .eq(Task::getCreatorId, teacherId)
                .eq(Task::getIsPublished, true));
        if (published.isEmpty()) {
            return List.of();
        }
        List<Long> taskIds = published.stream().map(Task::getId).toList();
        Map<Long, Long> pendingCounts = new HashMap<>();
        for (Map<String, Object> row : submissionService.listMaps(new QueryWrapper<Submission>()
                .select("task_id AS taskId", "COUNT(*) AS cnt")
                .in("task_id", taskIds)
                .in("status", SubmissionStatus.SUBMITTED, SubmissionStatus.RESUBMITTED)
                .groupBy("task_id"))) {
            Object taskId = row.get("taskId");
            Object count = row.get("cnt");
            if (taskId instanceof Number && count instanceof Number && ((Number) count).longValue() > 0) {
                pendingCounts.put(((Number) taskId).longValue(), ((Number) count).longValue());
            }
        }
        if (pendingCounts.isEmpty()) {
            return List.of();
        }
        Set<Long> courseIds = new LinkedHashSet<>();
        for (Task task : published) {
            if (pendingCounts.containsKey(task.getId()) && task.getCourseId() != null) {
                courseIds.add(task.getCourseId());
            }
        }
        Map<Long, String> courseNames = new HashMap<>();
        if (!courseIds.isEmpty()) {
            for (Course course : courseService.listByIds(courseIds)) {
                courseNames.put(course.getId(), course.getName());
            }
        }
        List<PendingGradingItemVO> items = new ArrayList<>();
        for (Task task : published) {
            Long pending = pendingCounts.get(task.getId());
            if (pending == null) {
                continue;
            }
            items.add(new PendingGradingItemVO(task.getCourseId(), courseNames.get(task.getCourseId()),
                    task.getId(), task.getTitle(), task.getTaskType(), task.getDueDate(), pending));
        }
        items.sort(Comparator
                .comparing(PendingGradingItemVO::getCourseName, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(PendingGradingItemVO::getDueDate, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(PendingGradingItemVO::getTaskId));
        return items;
    }

    // ===================== 目标教学班 =====================

    /** 查询任务可见范围与目标教学班。 */
    public Map<String, Object> targets(Long id, Authentication auth) {
        Task task = requireTask(id);
        activityVisibilityGuard.assertVisibleTask(task, auth);
        return ActivityTargetsPayload.of(
                ActivityVisibility.normalize(task.getVisibility()),
                activityTargetService.taskTargetClassIds(id));
    }

    /** 设置任务目标教学班（教师权限；管理员 403）。 */
    public Map<String, Object> updateTargets(Long id, ActivityTargetDTO targets, Authentication auth) {
        activityVisibilityGuard.assertNotAdmin(auth);
        Task existing = requireTask(id);
        courseAccessControl.assertCanManageCourseForWrite(existing.getCourseId(), auth);
        String visibility = activityTargetService.normalizeAndValidate(
                id, existing.getCourseId(), targets.getVisibility(), targets.getTeachingClassIds(), false);
        Task patch = new Task();
        patch.setId(id);
        patch.setVisibility(visibility);
        taskService.updateById(patch);
        activityTargetService.replaceTaskTargets(id, visibility, targets.getTeachingClassIds());
        return ActivityTargetsPayload.of(visibility, activityTargetService.taskTargetClassIds(id));
    }

    // ===================== 写面 =====================

    /**
     * 创建任务。
     *
     * <p>客户端只能决定内容与可见范围：归属、状态、发布标记全部服务端写入。</p>
     */
    public TaskVO create(TaskSaveDTO dto, Authentication auth) {
        Task task = dto.toEntity();
        task.setCreatorId((Long) auth.getPrincipal());
        if (task.getIsPublished() == null) {
            task.setIsPublished(false);
        }
        task.setStatus("DRAFT");
        courseAccessControl.assertCanManageCourseForWrite(task.getCourseId(), auth);
        String requestedVisibility = ActivityVisibility.normalizeOrNull(task.getVisibility());
        if (ActivityVisibility.CLASSES.equals(requestedVisibility)
                || (task.getTeachingClassIds() != null && !task.getTeachingClassIds().isEmpty())) {
            activityVisibilityGuard.assertNotAdmin(auth);
        }
        String visibility = activityTargetService.normalizeAndValidate(
                null, task.getCourseId(), task.getVisibility(), task.getTeachingClassIds(), false);
        task.setVisibility(visibility);
        applyQuestionIds(task, dto.getQuestionIds(), task.getCourseId());
        taskService.save(task);
        activityTargetService.replaceTaskTargets(task.getId(), visibility, task.getTeachingClassIds());
        return TaskVO.from(task);
    }

    /**
     * 写入作业挂题（题目化作业）。
     *
     * <p>校验口径与章节测验同源：题目必须存在、启用中、且属于本课程——否则学生会拿到
     * 别的课程或已停用的题目。作业侧<b>不限制题型</b>（作业允许简答题，章节测验只允许客观题）。</p>
     */
    private void applyQuestionIds(Task task, List<Long> questionIds, Long courseId) {
        if (questionIds == null) {
            return;
        }
        List<Long> ids = questionIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            task.setQuestionIds(null);
            return;
        }
        Map<Long, Question> questions = new LinkedHashMap<>();
        for (Question question : questionService.listByIds(ids)) {
            if (question != null && question.getId() != null) {
                questions.put(question.getId(), question);
            }
        }
        for (Long questionId : ids) {
            Question question = questions.get(questionId);
            if (question == null || !Objects.equals(courseId, question.getCourseId())
                    || !Boolean.TRUE.equals(question.getIsActive())) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "题目不存在、已停用或不属于本课程");
            }
        }
        task.setQuestionIds(com.aicourse.shared.persistence.JsonUtils.toJson(ids));
    }

    /**
     * 更新任务。
     *
     * <p>{@code courseId} 沿用原任务课程；仅在请求真的带了 visibility 或 teachingClassIds 时
     * 才重算可见性并重写目标表——否则一次「只改标题」的保存会静默清空目标教学班。</p>
     */
    public TaskVO update(Long id, TaskSaveDTO dto, Authentication auth) {
        Task task = dto.toEntity();
        Task existing = requireWritableTask(id, auth);
        boolean targetsTouched = task.getVisibility() != null || task.getTeachingClassIds() != null;
        String normalizedVisibility = null;
        if (targetsTouched) {
            // 管理员不得修改目标教学班（WP6 验收第 4 条）
            activityVisibilityGuard.assertNotAdmin(auth);
            String effectiveVisibility = task.getVisibility() != null
                    ? task.getVisibility() : existing.getVisibility();
            normalizedVisibility = activityTargetService.normalizeAndValidate(
                    id, existing.getCourseId(), effectiveVisibility, task.getTeachingClassIds(), false);
            task.setVisibility(normalizedVisibility);
        }
        task.setId(id);
        task.setCourseId(existing.getCourseId());
        // 挂题：请求带了 questionIds 才改（与可见性同口径，避免「只改标题」清空已挂题目）
        if (dto.getQuestionIds() != null) {
            applyQuestionIds(task, dto.getQuestionIds(), existing.getCourseId());
        } else {
            task.setQuestionIds(existing.getQuestionIds());
        }
        taskService.updateById(task);
        if (targetsTouched) {
            activityTargetService.replaceTaskTargets(id, normalizedVisibility, task.getTeachingClassIds());
        }
        return TaskVO.from(taskService.getById(id));
    }

    /** 删除任务。 */
    public void delete(Long id, Authentication auth) {
        requireWritableTask(id, auth);
        taskService.removeById(id);
    }

    /** 发布任务：管理员治理只读，不代教师发布（WP6）。 */
    public TaskVO publish(Long id, Authentication auth) {
        activityVisibilityGuard.assertNotAdmin(auth);
        requireWritableTask(id, auth);
        return TaskVO.from(taskService.publishTask(id));
    }

    /**
     * 延长截止日期。
     *
     * <p>日期解析走 {@link LenientDateTimeParser}（B-13 ⑨），解析失败仍是 400 而不是 500。</p>
     */
    public TaskVO extendDeadline(Long id, String newDueDateText, String reason, Authentication auth) {
        if (newDueDateText == null || newDueDateText.isBlank()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "新的截止日期不能为空");
        }
        LocalDateTime newDueDate;
        try {
            newDueDate = LenientDateTimeParser.parse(newDueDateText);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ApiCode.BAD_REQUEST,
                    "截止日期格式不正确；" + LenientDateTimeParser.FORMAT_HINT);
        }
        requireWritableTask(id, auth);
        return TaskVO.from(taskService.extendDeadline(id, newDueDate, reason));
    }

    /** 复制任务（可自定义新标题）。 */
    public TaskVO copy(Long id, String newTitle, Authentication auth) {
        requireWritableTask(id, auth);
        return TaskVO.from(taskService.copyTask(id, newTitle));
    }

    // ===================== 内部 =====================

    private Task requireTask(Long id) {
        Task task = taskService.getById(id);
        if (task == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "任务不存在");
        }
        return task;
    }

    /**
     * 取「当前用户可管理」的任务：取任务（404）→ 课程管理权（403）。
     *
     * <p>改造前这两步在 8 个端点各写一遍，漏一步就是越权；这里合成唯一入口。</p>
     */
    private Task requireManageableTask(Long id, Authentication auth) {
        Task task = requireTask(id);
        courseAccessControl.assertCanManageCourse(task.getCourseId(), auth);
        return task;
    }

    /**
     * 取「当前用户可写」的任务：可管理 + 课程未结课归档。
     *
     * <p>与 {@link #requireManageableTask} 分开：教师结课后仍要能看完成情况（读），
     * 但不能再改题面、延期、复制或发布。</p>
     */
    private Task requireWritableTask(Long id, Authentication auth) {
        Task task = requireTask(id);
        courseAccessControl.assertCanManageCourseForWrite(task.getCourseId(), auth);
        return task;
    }

}
