package com.aicourse.assessment.application;

import com.aicourse.communication.model.Reminder;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.assessment.model.constant.SubmissionStatus;
import com.aicourse.assessment.api.dto.AssignmentSubmitDTO;
import com.aicourse.assessment.api.dto.GradeDTO;
import com.aicourse.assessment.api.dto.SubmissionCreateDTO;
import com.aicourse.assessment.api.dto.SubmissionResubmitDTO;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.web.PageSupport;
import com.aicourse.shared.web.PagedResponse;
import com.aicourse.shared.security.RoleConstants;
import com.aicourse.assessment.model.SubmissionVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.security.SubmissionAccessControl;
import com.aicourse.assessment.domain.AssignmentQuestionService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.analytics.model.UnsubmittedStudentVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

/**
 * 作业提交与评分用例编排（application 层）。
 *
 * <p><b>这一层为什么存在</b>：提交/评分这批端点的实质不是「接 HTTP」，而是「编排一次完整动作」——
 * 对象级授权 → 领域写入 → 提交后副作用（异步 AI 预批改）。这些步骤原先散在
 * {@code SubmissionController} 里，代价有三个，且都是实际踩过的：</p>
 * <ul>
 *   <li><b>双轨分叉</b>：同一个「提交作业」用例有两条入口（{@code POST /submissions} 与
 *       {@code POST /student/assignments/{id}/submit}）。两条各自写了一份授权与副作用，
 *       结果学生入口漏掉了 AI 预批改，且任务空值时一边 404、一边 NPE。收口到这里后，
 *       两条入口只是参数形状不同，动作序列由同一段代码决定。</li>
 *   <li><b>持久化细节泄漏</b>：催交名单/未提交名单的查询条件（招生课程在册 × 非草稿提交差集）
 *       原先写在控制器里，表结构一动就要改 Web 层。</li>
 *   <li><b>异步副作用住在 Web 层</b>：{@code CompletableFuture.runAsync(..., aiGradingExecutor)}
 *       写在控制器方法体里，控制器因此被迫注入线程池；换一个调用入口（定时任务、CLI）就没有预批改。
 *       现在预批改属于用例的一部分。</li>
 * </ul>
 *
 * <p><b>事务边界（与 3C-3 提交锁的关系，本批重点复核）</b>：本层刻意<b>不加</b>
 * {@code @Transactional}。事务仍由 {@code SubmissionServiceImpl} 的门面方法创建，
 * {@code SubmissionWriteComponent} 里的 {@code SubmissionSubmitGuard.Lease} 是 try-with-resources，
 * 在组件方法退出时 close。也就是说：</p>
 * <pre>
 * controller → application（无事务） → SubmissionServiceImpl.submitAssignment（开启事务）
 *                                          └─ component：acquire 锁 → 读改写 → lease.close() 释放锁
 * </pre>
 * <p>锁的持有区间仍然严格落在「同一事务内的一次读改写序列」上；本层多一级调用不会把锁提前释放，
 * 也不会把锁扩大到跨越异步任务（异步预批改在本层事务之外、提交返回之后触发）。
 * 若日后有人给本层加上 {@code @Transactional}，锁的释放点会挪到外层事务末尾，
 * 释放时机反而变晚（同一 (taskId, studentId) 的并发窗口被拉长），故以架构用例钉住：
 * {@code ArchitectureTest#submissionApplicationShouldStayNonTransactional} 断言本包方法不带
 * {@code @Transactional}，{@code #submissionApplicationShouldNotTouchDomainComponents} 断言本包不直接依赖
 * {@code service.component}。</p>
 */
@Slf4j
@Service
public class SubmissionApplicationService {

    private final SubmissionService submissionService;
    private final SubmissionAccessControl accessControl;
    private final CourseAccessControl courseAccessControl;
    private final TaskService taskService;
    private final CourseEnrollmentService enrollmentService;
    private final UserService userService;
    private final NotificationService notificationService;
    private final Executor aiGradingExecutor;
    /** 题目化作业契约：按题判分、客观题自动定分、错题收录（作业未挂题时不介入）。 */
    private final AssignmentQuestionService assignmentQuestion;

    public SubmissionApplicationService(SubmissionService submissionService,
                                        SubmissionAccessControl accessControl,
                                        CourseAccessControl courseAccessControl,
                                        TaskService taskService,
                                        CourseEnrollmentService enrollmentService,
                                        UserService userService,
                                        NotificationService notificationService,
                                        @Qualifier("aiGradingExecutor") Executor aiGradingExecutor,
                                        AssignmentQuestionService assignmentQuestion) {
        this.submissionService = submissionService;
        this.accessControl = accessControl;
        this.courseAccessControl = courseAccessControl;
        this.taskService = taskService;
        this.enrollmentService = enrollmentService;
        this.userService = userService;
        this.notificationService = notificationService;
        this.aiGradingExecutor = aiGradingExecutor;
        this.assignmentQuestion = assignmentQuestion;
    }

    // ===================== 写：提交/草稿/重交/评分/退回/AI评分 =====================

    /**
     * 我的提交记录（按 studentId 归属过滤，创建时间倒序）。
     */
    public PagedResponse<SubmissionVO> mySubmissions(Long studentId, long page, long size) {
        Page<Submission> result = submissionService.page(Page.of(page, clampPageSize(size)),
                new LambdaQueryWrapper<Submission>()
                        .eq(Submission::getStudentId, studentId)
                        .orderByDesc(Submission::getCreatedAt));
        PagedResponse<SubmissionVO> response = PageSupport.toPage(result, SubmissionVO::from);
        submissionService.applyStudentVisibility(response.getList());
        return response;
    }

    /**
     * 指定任务下的提交记录。
     * <p>学生视角强制仅本人提交（防查看全班作业）；教师/管理员在可列任务的课程范围内看全部。</p>
     */
    public PagedResponse<SubmissionVO> listByTask(Long taskId, long page, long size, Authentication auth) {
        accessControl.assertCanListTask(taskId, auth);
        LambdaQueryWrapper<Submission> queryWrapper = new LambdaQueryWrapper<Submission>()
                .eq(Submission::getTaskId, taskId);
        if (RoleConstants.STUDENT.equals(AccessSupport.roleOf(auth))) {
            queryWrapper.eq(Submission::getStudentId, (Long) auth.getPrincipal());
        }
        PagedResponse<SubmissionVO> response = PageSupport.toPage(
                submissionService.page(Page.of(page, clampPageSize(size)), queryWrapper), SubmissionVO::from);
        enrichStudentIdentity(response.getList());
        if (RoleConstants.STUDENT.equals(AccessSupport.roleOf(auth))) {
            submissionService.applyStudentVisibility(response.getList());
        }
        return response;
    }

    /**
     * 提交详情：授权 + 出参回填提交人姓名/学号。
     *
     * <p>此前控制器直接 {@code SubmissionVO.from(service.getById(id))}，批改页只能显示「学生 #4」。</p>
     */
    public SubmissionVO detail(Long id, Authentication auth) {
        accessControl.assertReadable(id, auth);
        SubmissionVO vo = SubmissionVO.from(submissionService.getById(id));
        enrichStudentIdentity(Collections.singletonList(vo));
        if (RoleConstants.STUDENT.equals(AccessSupport.roleOf(auth))) {
            submissionService.applyStudentVisibility(Collections.singletonList(vo));
        }
        return vo;
    }

    /**
     * 批量回填提交人身份：一次 {@code listByIds}，不做逐条查询。
     *
     * <p>取不到用户时保持 null，由前端回落「学生 #id」——不抛错，避免一条脏数据打挂整页批改列表。</p>
     */
    private void enrichStudentIdentity(List<SubmissionVO> submissions) {
        if (submissions == null || submissions.isEmpty()) {
            return;
        }
        Set<Long> studentIds = new LinkedHashSet<>();
        for (SubmissionVO vo : submissions) {
            if (vo != null && vo.getStudentId() != null) {
                studentIds.add(vo.getStudentId());
            }
        }
        if (studentIds.isEmpty()) {
            return;
        }
        Map<Long, User> students = new HashMap<>();
        for (User user : userService.listByIds(studentIds)) {
            students.put(user.getId(), user);
        }
        for (SubmissionVO vo : submissions) {
            if (vo != null && vo.getStudentId() != null) {
                vo.withStudent(students.get(vo.getStudentId()));
            }
        }
    }

    /**
     * T-11：提交列表单页上限 100 条。全局 maxLimit 为 1000，一次拉 1000 条带全文的提交代价过高。
     */
    private static long clampPageSize(long size) {
        if (size <= 0) {
            return 10;
        }
        return Math.min(size, 100);
    }

    public Submission submit(SubmissionCreateDTO body, Authentication auth) {
        return doSubmit(body.getTaskId(), body.getContent(), body.getFileUrls(), body.getAnswers(), auth);
    }

    /**
     * 提交作业（{@code POST /student/assignments/{id}/submit} 入口）。
     *
     * <p>与 {@link #submit} 共用同一段动作序列：任务存在性（404）+ 任务可读（发布态/选课/授课关系）
     * → 领域写入 → 异步预批改。此前该入口没有预批改，也不做任务存在性判断，属双轨遗漏。</p>
     */
    public Submission submitForAssignment(Long assignmentId, AssignmentSubmitDTO body, Authentication auth) {
        return doSubmit(assignmentId, body.getContent(), body.getFileUrls(), body.getAnswers(), auth);
    }

    /** 保存草稿（与学生提交同源，复用同一行草稿，不计入次数）。 */
    public Submission saveDraft(SubmissionCreateDTO body, Authentication auth) {
        Long userId = principalId(auth);
        Task task = accessControl.assertCanSubmitTask(body.getTaskId(), auth);
        if (body.getAnswers() != null) {
            return submissionService.saveDraft(task.getId(), userId, body.getContent(),
                    body.getFileUrls(), body.getAnswers());
        }
        return submissionService.saveDraft(task.getId(), userId, body.getContent(), body.getFileUrls());
    }

    /** 重新提交（仅提交者本人或任教教师，读权限断言）。 */
    public Submission resubmit(Long submissionId, SubmissionResubmitDTO body, Authentication auth) {
        accessControl.assertReadable(submissionId, auth);
        Submission existing = submissionService.getById(submissionId);
        if (existing != null && RoleConstants.STUDENT.equals(AccessSupport.roleOf(auth))) {
            accessControl.assertTaskStarted(taskService.getById(existing.getTaskId()), auth);
        }
        Submission submission = submissionService.resubmit(submissionId, body.getContent(), body.getFileUrls());
        Task task = taskService.getById(submission.getTaskId());
        notifyTeacherOfSubmission(task, submission, submission.getStudentId(), true);
        // T-14：重交同样触发 AI 预批，保证教师看到的建议与最新作答一致
        triggerAiPreGrade(submission.getId());
        return submission;
    }

    /** 教师评分（管理权限断言）。 */
    public Submission grade(Long submissionId, GradeDTO grade, Authentication auth) {
        accessControl.assertManageable(submissionId, auth);
        if (grade.getRubricScores() != null && !grade.getRubricScores().isEmpty()) {
            if (grade.getQuestionScores() != null && !grade.getQuestionScores().isEmpty()) {
                throw new com.aicourse.shared.web.exception.BusinessException(
                        com.aicourse.shared.web.ApiCode.BAD_REQUEST, "量规给分与按题给分不能同时使用");
            }
            return submissionService.gradeSubmissionWithRubric(
                    submissionId, grade.getScore(), grade.getFeedback(), principalId(auth),
                    grade.getRubricScores());
        }
        if (grade.getQuestionScores() == null || grade.getQuestionScores().isEmpty()) {
            return submissionService.gradeSubmission(
                    submissionId, grade.getScore(), grade.getFeedback(), principalId(auth));
        }
        return submissionService.gradeSubmission(
                submissionId, grade.getScore(), grade.getFeedback(), principalId(auth),
                grade.getQuestionScores());
    }

    /** 退回作业（管理权限断言）。退回后通知学生按意见重交。 */
    public Submission returnSubmission(Long submissionId, String reason, Authentication auth) {
        accessControl.assertManageable(submissionId, auth);
        Submission submission = submissionService.returnSubmission(submissionId, reason);
        notifyStudentOfReturn(submission, reason);
        return submission;
    }

    /**
     * 批量退回：逐份复用 {@link #returnSubmission}，单份失败不拖垮整批。
     *
     * <p>没有把整批放进一个事务，是因为逐份退回各自要发通知、写退回原因，且教师需要知道
     * 哪几份没成功；返回成功/失败明细比整批回滚更有用。任务归属先校验一次，后续每份仍走
     * {@link SubmissionAccessControl#assertManageable} 的对象级兜底。</p>
     */
    public BatchReturnOutcome batchReturn(Long taskId, List<Long> submissionIds,
                                          String reason, Authentication auth) {
        requireManageableTask(taskId, auth);
        if (submissionIds == null || submissionIds.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "请选择要退回的提交");
        }
        List<Long> ids = new ArrayList<>(new LinkedHashSet<>(submissionIds));
        if (ids.size() > 200) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "单次最多退回 200 份提交");
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "请填写退回原因");
        }
        int success = 0;
        List<BatchReturnFailure> failures = new ArrayList<>();
        for (Long id : ids) {
            if (id == null) {
                failures.add(new BatchReturnFailure(null, "提交 ID 为空"));
                continue;
            }
            Submission submission = submissionService.getById(id);
            if (submission == null) {
                failures.add(new BatchReturnFailure(id, "提交记录不存在"));
                continue;
            }
            if (!taskId.equals(submission.getTaskId())) {
                failures.add(new BatchReturnFailure(id, "提交不属于当前作业"));
                continue;
            }
            try {
                returnSubmission(id, reason, auth);
                success++;
            } catch (BusinessException e) {
                log.warn("批量退回提交 {} 失败：{}", id, e.getMessage());
                failures.add(new BatchReturnFailure(id, e.getMessage()));
            }
        }
        return new BatchReturnOutcome(success, failures.size(), failures);
    }

    /** 批量退回结果；失败明细保留提交 ID 与原因，供前端逐条展示。 */
    public record BatchReturnOutcome(int successCount, int failureCount,
                                     List<BatchReturnFailure> failures) {
    }

    public record BatchReturnFailure(Long submissionId, String message) {
    }

    /** 触发/重跑 AI 评分（管理权限断言）。 */
    public Submission aiGrade(Long submissionId, Authentication auth) {
        accessControl.assertManageable(submissionId, auth);
        return submissionService.aiGradeSubmission(submissionId);
    }

    // ===================== 读 + 催交（教师侧名单） =====================

    /**
     * 任务未提交学生名单：课程在册（{@code enrollment.isActive}）− 已有非草稿提交的学生。
     */
    public List<UnsubmittedStudentVO> unsubmittedStudents(Long taskId, Authentication auth) {
        Task task = requireManageableTask(taskId, auth);
        return unsubmittedStudentsOf(task).stream().map(UnsubmittedStudentVO::from).toList();
    }

    /**
     * 一键催交：给未提交学生批量投递系统通知。
     *
     * <p>刻意不建 {@code Reminder} 定时任务——催交是即时动作，建 PENDING 任务还要额外触发 send-due。</p>
     */
    public ReminderOutcome remindUnsubmitted(Long taskId, Authentication auth) {
        Task task = requireManageableTask(taskId, auth);
        List<User> students = unsubmittedStudentsOf(task);
        if (students.isEmpty()) {
            return new ReminderOutcome(0, "没有未提交的学生");
        }
        List<Long> userIds = students.stream().map(User::getId).collect(Collectors.toList());
        String title = "作业催交：" + task.getTitle();
        String content = task.getDueDate() != null
                ? "请在 " + task.getDueDate().toString().replace('T', ' ') + " 前完成并提交；逾期将按规则扣分。"
                : "请尽快完成并提交。";
        notificationService.batchSendNotifications(userIds, title, content, "SYSTEM", "TASK_REMIND", "MEDIUM",
                "/assignment/" + taskId, null);
        return new ReminderOutcome(userIds.size(), "已向 " + userIds.size() + " 名学生发送催交通知");
    }

    /** 催交结果（计数 + 提示文案，文案由本层产生以保持与改造前逐字一致）。 */
    public record ReminderOutcome(int count, String message) {
    }

    // ===================== 内部 =====================

    /**
     * 提交动作序列：授权 → 领域写入 → 异步预批改。
     *
     * <p>题目化作业（{@code tasks.question_ids} 非空）走「按题判分」：客观题提交即判、
     * 错题给正确答案与解析并收录错题本；主观题由 AI 出建议、教师终审。</p>
     */
    private Submission doSubmit(Long taskId, String content, List<String> fileUrls,
                                Map<Long, String> answers, Authentication auth) {
        // T-04：提交只能由学生发起——教师/管理员调用会以自己 userId 落一条「学生提交」脏行
        if (!RoleConstants.STUDENT.equals(AccessSupport.roleOf(auth))) {
            throw new BusinessException(ApiCode.FORBIDDEN, "仅学生可提交作业");
        }
        // T-09：空提交无意义（纯空白文本视为空）；题目化作业按题作答也算有效提交
        boolean noContent = content == null || content.isBlank();
        boolean noFiles = fileUrls == null || fileUrls.isEmpty();
        boolean noAnswers = answers == null || answers.isEmpty();
        if (noContent && noFiles && noAnswers) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "请填写作答内容或上传附件");
        }
        Long studentId = principalId(auth);
        // 对象级校验：任务存在（404）+ 发布态/选课/授课关系（403）。
        // 服务层仍保留发布/截止/次数/逾期策略，职责不重叠。
        Task task = accessControl.assertCanSubmitTask(taskId, auth);
        // 题目化作业：作答内容以按题作答为准，文本内容仅作补充说明
        String effectiveContent = content;
        if (assignmentQuestion != null && task != null
                && !assignmentQuestion.questionIdsOf(task).isEmpty()) {
            String subjective = assignmentQuestion.subjectiveText(task, answers);
            effectiveContent = mergeContent(content, subjective);
        }
        Submission submission = submissionService.submitAssignment(taskId, studentId, effectiveContent, fileUrls);
        // 题目化作业：客观题自动判分并回写（错题给正确答案与解析、收录错题本）
        if (assignmentQuestion != null && task != null && !assignmentQuestion.questionIdsOf(task).isEmpty()) {
            gradeObjectiveQuestions(task, studentId, answers, submission);
        }
        // T-12：通知课程教师有新提交；T-14 同源，预批改仍走异步
        notifyTeacherOfSubmission(task, submission, studentId, false);
        triggerAiPreGrade(submission.getId());
        return submission;
    }

    /** 客观题自动判分并回写提交记录（失败只记日志，不影响提交成功）。 */
    private void gradeObjectiveQuestions(Task task, Long studentId, Map<Long, String> answers,
                                        Submission submission) {
        try {
            assignmentQuestion.gradeAndApply(task, studentId, answers, submission);
        } catch (RuntimeException e) {
            log.warn("作业客观题自动判分失败（不影响提交成功，可由教师手动批改）: taskId={}, studentId={}, err={}",
                    task.getId(), studentId, e.getMessage());
        }
    }

    /** 合并学生填写的文本与主观题作答文本（两者都有时以空行分隔，原文在前）。 */
    private String mergeContent(String content, String subjective) {
        if (subjective == null || subjective.isBlank()) {
            return content;
        }
        if (content == null || content.isBlank()) {
            return subjective;
        }
        return content + "\n\n" + subjective;
    }

    /**
     * T-12：学生提交/重交后通知课程教师（单条落库 + 实时推送）。
     * <p>通知失败只记 warn——提交已成功，不能因为消息通道异常让学生重交。</p>
     */
    private void notifyTeacherOfSubmission(Task task, Submission submission, Long studentId, boolean resubmitted) {
        try {
            if (task == null || task.getCreatorId() == null || submission == null) {
                return;
            }
            User student = userService.getById(studentId);
            String studentName = student != null && student.getFullName() != null && !student.getFullName().isBlank()
                    ? student.getFullName() : "学生";
            Map<String, Object> eventData = new HashMap<>();
            eventData.put("taskId", task.getId());
            eventData.put("taskTitle", task.getTitle());
            eventData.put("courseId", task.getCourseId());
            eventData.put("teacherId", task.getCreatorId());
            eventData.put("studentName", studentName);
            eventData.put("submissionId", submission.getId());
            eventData.put("attemptNumber", submission.getAttemptNumber());
            eventData.put("resubmitted", resubmitted);
            notificationService.onEvent("SUBMISSION_CREATED", eventData);
        } catch (RuntimeException e) {
            log.warn("作业提交通知教师失败（不影响提交）: submissionId={}",
                    submission != null ? submission.getId() : null, e);
        }
    }

    /**
     * 退回后通知学生（带回退原因与作业跳转）。
     * <p>通知失败只记 warn：退回已落库，学生下次打开作业页同样能看到「已退回 + 原因」，
     * 不能因为消息通道异常让退回操作失败。</p>
     */
    private void notifyStudentOfReturn(Submission submission, String reason) {
        try {
            if (submission == null || submission.getStudentId() == null) {
                return;
            }
            Task task = submission.getTaskId() != null ? taskService.getById(submission.getTaskId()) : null;
            notificationService.publishEvent(new com.aicourse.communication.domain.NotificationEvent.SubmissionReturned(
                    submission.getStudentId(),
                    task != null ? task.getId() : null,
                    task != null ? task.getTitle() : "",
                    submission.getId(),
                    reason), null);
        } catch (RuntimeException e) {
            log.warn("作业退回通知学生失败（不影响退回）: submissionId={}",
                    submission != null ? submission.getId() : null, e);
        }
    }

    /**
     * 异步 AI 预批改：不阻塞提交响应，失败只记日志（提交主流程绝不因预批改失败而回滚）。
     */
    private void triggerAiPreGrade(Long submissionId) {
        if (aiGradingExecutor == null) {
            return;
        }
        Long savedId = submissionId;
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            try {
                submissionService.aiGradeSubmission(savedId);
                log.info("AI预批改完成: submissionId={}", savedId);
            } catch (Exception e) {
                log.warn("AI预批改失败（不影响提交流程）: submissionId={}", savedId, e);
            }
        }, aiGradingExecutor);
    }

    /** 取任务并校验当前用户可管理其所属课程。 */
    private Task requireManageableTask(Long taskId, Authentication auth) {
        Task task = taskId != null ? taskService.getById(taskId) : null;
        if (task == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "作业任务不存在");
        }
        if (task.getCourseId() == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "任务未关联课程");
        }
        courseAccessControl.assertCanManageCourse(task.getCourseId(), auth);
        return task;
    }

    /** 课程在册学生中，尚未正式提交该任务的人（按账号排序，便于教师核对）。 */
    private List<User> unsubmittedStudentsOf(Task task) {
        List<CourseEnrollment> enrollments = enrollmentService.list(
                new LambdaQueryWrapper<CourseEnrollment>()
                        .eq(CourseEnrollment::getCourseId, task.getCourseId())
                        .eq(CourseEnrollment::getIsActive, true));
        if (enrollments.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> enrolledIds = enrollments.stream()
                .map(CourseEnrollment::getStudentId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<Submission> submitted = submissionService.list(
                new LambdaQueryWrapper<Submission>()
                        .eq(Submission::getTaskId, task.getId())
                        .ne(Submission::getStatus, SubmissionStatus.DRAFT));
        Set<Long> submittedIds = submitted.stream()
                .map(Submission::getStudentId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        enrolledIds.removeAll(submittedIds);
        if (enrolledIds.isEmpty()) {
            return new ArrayList<>();
        }
        return userService.listByIds(enrolledIds).stream()
                .sorted((a, b) -> String.valueOf(a.getUsername()).compareTo(String.valueOf(b.getUsername())))
                .collect(Collectors.toList());
    }

    private Long principalId(Authentication auth) {
        return AccessSupport.requirePrincipalId(auth);
    }
}
