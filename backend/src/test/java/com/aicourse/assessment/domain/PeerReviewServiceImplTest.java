package com.aicourse.assessment.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.assessment.model.command.PeerReviewConfigDTO;
import com.aicourse.assessment.model.command.PeerReviewSubmitDTO;
import com.aicourse.assessment.model.PeerReviewAssignment;
import com.aicourse.assessment.model.PeerReviewConfig;
import com.aicourse.assessment.model.PeerReviewFlag;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.course.model.TaskRubricCriterion;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.assessment.infrastructure.PeerReviewAssignmentMapper;
import com.aicourse.assessment.infrastructure.PeerReviewConfigMapper;
import com.aicourse.assessment.infrastructure.PeerReviewFlagMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.TaskRubricService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.assessment.model.PeerReviewVOs;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 作业自评/互评（L0-05）：默认关闭、分配排除本人、质量提示与形成性汇总。 */
class PeerReviewServiceImplTest {

    private PeerReviewConfigMapper configMapper;
    private PeerReviewAssignmentMapper assignmentMapper;
    private PeerReviewFlagMapper flagMapper;
    private TaskService taskService;
    private SubmissionService submissionService;
    private UserService userService;
    private TaskRubricService rubricService;
    private CourseAccessControl accessControl;
    private PeerReviewServiceImpl service;
    private Authentication teacher;
    private Authentication student;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), PeerReviewConfig.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), PeerReviewAssignment.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), PeerReviewFlag.class);
        configMapper = mock(PeerReviewConfigMapper.class);
        assignmentMapper = mock(PeerReviewAssignmentMapper.class);
        flagMapper = mock(PeerReviewFlagMapper.class);
        taskService = mock(TaskService.class);
        submissionService = mock(SubmissionService.class);
        userService = mock(UserService.class);
        rubricService = mock(TaskRubricService.class);
        accessControl = mock(CourseAccessControl.class);
        service = new PeerReviewServiceImpl(configMapper, assignmentMapper, flagMapper, taskService,
                submissionService, userService, rubricService, accessControl);
        teacher = auth(2L, "TEACHER");
        student = auth(4L, "STUDENT");
    }

    private Authentication auth(Long id, String role) {
        return new UsernamePasswordAuthenticationToken(id, "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private Task task(Long id, LocalDateTime due) {
        Task task = new Task();
        task.setId(id);
        task.setCourseId(4178L);
        task.setMaxScore(new BigDecimal("100"));
        task.setDueDate(due);
        return task;
    }

    private Submission submission(Long id, Long studentId, String score) {
        Submission row = new Submission();
        row.setId(id);
        row.setTaskId(7L);
        row.setStudentId(studentId);
        row.setStatus("GRADED");
        row.setScore(score == null ? null : new BigDecimal(score));
        row.setContent("作答 " + id);
        row.setFileUrls("[\"/uploads/a.pdf\"]");
        return row;
    }

    private PeerReviewAssignment assignment(Long id, Long submissionId, Long reviewerId, Long submitterId,
                                            boolean self, String status) {
        PeerReviewAssignment row = new PeerReviewAssignment();
        row.setId(id);
        row.setTaskId(7L);
        row.setSubmissionId(submissionId);
        row.setReviewerId(reviewerId);
        row.setSubmitterId(submitterId);
        row.setIsSelf(self);
        row.setStatus(status);
        return row;
    }

    private PeerReviewConfig config(boolean enabled, String self, String peer, int count) {
        PeerReviewConfig config = new PeerReviewConfig();
        config.setId(1L);
        config.setTaskId(7L);
        config.setEnabled(enabled);
        config.setSelfWeight(new BigDecimal(self));
        config.setPeerWeight(new BigDecimal(peer));
        config.setReviewerCount(count);
        config.setAnonymous(true);
        return config;
    }

    private User user(Long id, String name) {
        User user = new User();
        user.setId(id);
        user.setUsername("u" + id);
        user.setFullName(name);
        return user;
    }

    @Test
    @DisplayName("读取配置：无配置时默认关闭、互评 10%、教师 90%、2 人")
    void getConfig_defaultsWhenMissing() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));

        PeerReviewVOs.ConfigVO vo = service.getConfig(7L, student);

        assertFalse(vo.getEnabled());
        assertEquals(0, vo.getSelfWeight().compareTo(BigDecimal.ZERO));
        assertEquals(0, vo.getPeerWeight().compareTo(new BigDecimal("10")));
        assertEquals(0, vo.getTeacherWeight().compareTo(new BigDecimal("90")));
        assertEquals(2, vo.getReviewerCount());
        assertTrue(vo.getAnonymous());
    }

    @Test
    @DisplayName("保存配置：新建并归一权重；教师权重 = 100 - 自评 - 互评")
    void saveConfig_createsAndNormalizes() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        PeerReviewConfigDTO dto = new PeerReviewConfigDTO();
        dto.setEnabled(true);
        dto.setSelfWeight(new BigDecimal("10"));
        dto.setPeerWeight(new BigDecimal("20"));
        dto.setReviewerCount(3);

        PeerReviewVOs.ConfigVO vo = service.saveConfig(7L, dto, teacher);

        assertEquals(0, vo.getTeacherWeight().compareTo(new BigDecimal("70")));
        assertEquals(3, vo.getReviewerCount());
        verify(configMapper).insert(any(PeerReviewConfig.class));
    }

    @Test
    @DisplayName("保存配置：负数、合计超 100、人数越界、启用但权重全 0 都拒绝")
    void saveConfig_rejectsInvalid() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        assertThrows(BusinessException.class, () -> service.saveConfig(7L, configDto(true, "-1", "10", 2), teacher));
        assertThrows(BusinessException.class, () -> service.saveConfig(7L, configDto(true, "70", "40", 2), teacher));
        assertThrows(BusinessException.class, () -> service.saveConfig(7L, configDto(true, "10", "10", 0), teacher));
        assertThrows(BusinessException.class, () -> service.saveConfig(7L, configDto(true, "0", "0", 2), teacher));
        verify(configMapper, never()).insert(any(PeerReviewConfig.class));
    }

    private PeerReviewConfigDTO configDto(boolean enabled, String self, String peer, int count) {
        PeerReviewConfigDTO dto = new PeerReviewConfigDTO();
        dto.setEnabled(enabled);
        dto.setSelfWeight(new BigDecimal(self));
        dto.setPeerWeight(new BigDecimal(peer));
        dto.setReviewerCount(count);
        return dto;
    }

    @Test
    @DisplayName("分配：未启用、截止前、无提交、互评仅 1 份、已有提交评价均拒绝")
    void generate_rejectsInvalidStates() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        assertThrows(BusinessException.class, () -> service.generate(7L, teacher));

        when(configMapper.selectOne(any())).thenReturn(config(true, "0", "10", 2));
        when(taskService.getById(7L)).thenReturn(task(7L, LocalDateTime.now().plusDays(1)));
        assertThrows(BusinessException.class, () -> service.generate(7L, teacher));

        when(taskService.getById(7L)).thenReturn(task(7L, LocalDateTime.now().minusDays(1)));
        when(submissionService.list(org.mockito.ArgumentMatchers.<Wrapper<Submission>>any())).thenReturn(List.of());
        assertThrows(BusinessException.class, () -> service.generate(7L, teacher));

        when(submissionService.list(org.mockito.ArgumentMatchers.<Wrapper<Submission>>any())).thenReturn(List.of(submission(1L, 3L, "90")));
        assertThrows(BusinessException.class, () -> service.generate(7L, teacher));

        when(submissionService.list(org.mockito.ArgumentMatchers.<Wrapper<Submission>>any())).thenReturn(List.of(
                submission(1L, 3L, "90"), submission(2L, 4L, "80")));
        when(assignmentMapper.selectList(any())).thenReturn(List.of(
                assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.SUBMITTED)));
        assertThrows(BusinessException.class, () -> service.generate(7L, teacher));
        verify(assignmentMapper, never()).insert(any(PeerReviewAssignment.class));
    }

    @Test
    @DisplayName("分配：3 份提交、自评 + 每人 2 份互评，且互评不给自己")
    void generate_assignsSelfAndPeersWithoutSelf() {
        when(taskService.getById(7L)).thenReturn(task(7L, LocalDateTime.now().minusDays(1)));
        when(configMapper.selectOne(any())).thenReturn(config(true, "10", "20", 2));
        when(submissionService.list(org.mockito.ArgumentMatchers.<Wrapper<Submission>>any())).thenReturn(List.of(
                submission(1L, 3L, "90"), submission(2L, 4L, "80"), submission(3L, 5L, "70")));
        when(assignmentMapper.selectList(any())).thenReturn(List.of());

        int created = service.generate(7L, teacher);

        assertEquals(9, created);
        ArgumentCaptor<PeerReviewAssignment> captor = ArgumentCaptor.forClass(PeerReviewAssignment.class);
        verify(assignmentMapper, org.mockito.Mockito.times(9)).insert(captor.capture());
        for (PeerReviewAssignment row : captor.getAllValues()) {
            if (!Boolean.TRUE.equals(row.getIsSelf())) {
                assertFalse(row.getReviewerId().equals(row.getSubmitterId()), "互评不得分配给自己");
            }
        }
        assertEquals(3, captor.getAllValues().stream().filter(row -> Boolean.TRUE.equals(row.getIsSelf())).count());
    }

    @Test
    @DisplayName("分配：已有未提交的旧分派会先清空再重发")
    void generate_replacesPendingAssignments() {
        when(taskService.getById(7L)).thenReturn(task(7L, LocalDateTime.now().minusDays(1)));
        when(configMapper.selectOne(any())).thenReturn(config(true, "0", "10", 1));
        when(submissionService.list(org.mockito.ArgumentMatchers.<Wrapper<Submission>>any())).thenReturn(List.of(
                submission(1L, 3L, "90"), submission(2L, 4L, "80")));
        when(assignmentMapper.selectList(any())).thenReturn(List.of(
                assignment(9L, 1L, 4L, 3L, false, PeerReviewAssignment.PENDING)));

        int created = service.generate(7L, teacher);

        assertEquals(2, created);
        verify(flagMapper).delete(any());
        verify(assignmentMapper).delete(any());
    }

    @Test
    @DisplayName("教师分派列表：返回姓名、评语、质量标记与 rubric")
    void listAssignments_returnsTeacherView() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(assignmentMapper.selectList(any())).thenReturn(List.of(
                assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.SUBMITTED)));
        PeerReviewAssignment row = assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.SUBMITTED);
        row.setScore(new BigDecimal("80"));
        row.setComment("论证充分但缺少边界讨论");
        when(assignmentMapper.selectList(any())).thenReturn(List.of(row));
        when(submissionService.listByIds(any())).thenReturn(List.of(submission(1L, 3L, "90")));
        when(userService.listByIds(any())).thenReturn(List.of(user(3L, "张三"), user(4L, "李四")));
        TaskRubricCriterion criterion = new TaskRubricCriterion();
        criterion.setName("论证");
        criterion.setMaxScore(new BigDecimal("100"));
        when(rubricService.listByTask(7L)).thenReturn(List.of(criterion));
        PeerReviewFlag flag = new PeerReviewFlag();
        flag.setAssignmentId(1L);
        flag.setFlagType(PeerReviewFlag.TOO_SHORT);
        flag.setDetail("评语少于 10 字");
        when(flagMapper.selectList(any())).thenReturn(List.of(flag));

        PeerReviewVOs.AssignmentVO vo = service.listAssignments(7L, null, teacher).get(0);

        assertEquals("李四", vo.getReviewerName());
        assertEquals("张三", vo.getSubmitterName());
        assertEquals("论证", vo.getRubric().get(0).getName());
        assertEquals(PeerReviewFlag.TOO_SHORT, vo.getFlags().get(0).getFlagType());
        assertEquals(1, vo.getFileUrls().size());
        assertFalse(vo.getCanSubmit());
    }

    @Test
    @DisplayName("学生我的评价：未启用返回空；启用后不回作者身份")
    void listMine_respectsEnabledAndAnonymity() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        assertTrue(service.listMine(7L, student).isEmpty());

        when(configMapper.selectOne(any())).thenReturn(config(true, "10", "20", 2));
        when(assignmentMapper.selectList(any())).thenReturn(List.of(
                assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.PENDING)));
        when(submissionService.listByIds(any())).thenReturn(List.of(submission(1L, 3L, "90")));
        when(rubricService.listByTask(7L)).thenReturn(List.of());

        PeerReviewVOs.AssignmentVO vo = service.listMine(7L, student).get(0);

        assertEquals("作答 1", vo.getContent());
        assertNull(vo.getSubmitterName());
        assertTrue(vo.getCanSubmit());
    }

    @Test
    @DisplayName("提交评价：非本人分派 403，重复提交/缺分/越界/评语超长 400")
    void submit_rejectsInvalid() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(configMapper.selectOne(any())).thenReturn(config(true, "10", "20", 2));
        when(assignmentMapper.selectById(1L)).thenReturn(
                assignment(1L, 1L, 5L, 3L, false, PeerReviewAssignment.PENDING));
        assertThrows(BusinessException.class, () -> service.submit(7L, 1L, submitDto("80", "评语"), student));

        PeerReviewAssignment done = assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.SUBMITTED);
        when(assignmentMapper.selectById(1L)).thenReturn(done);
        assertThrows(BusinessException.class, () -> service.submit(7L, 1L, submitDto("80", "评语"), student));

        PeerReviewAssignment pending = assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.PENDING);
        when(assignmentMapper.selectById(1L)).thenReturn(pending);
        assertThrows(BusinessException.class, () -> service.submit(7L, 1L, submitDto(null, "评语"), student));
        assertThrows(BusinessException.class, () -> service.submit(7L, 1L, submitDto("101", "评语"), student));
        assertThrows(BusinessException.class, () -> service.submit(7L, 1L, submitDto("80", "字".repeat(1001)), student));
        verify(assignmentMapper, never()).updateById(any(PeerReviewAssignment.class));
    }

    @Test
    @DisplayName("提交评价：短评语 + 过快 + 偏离均分自动打质量标记")
    void submit_writesQualityFlags() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(configMapper.selectOne(any())).thenReturn(config(true, "0", "20", 2));
        PeerReviewAssignment pending = assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.PENDING);
        when(assignmentMapper.selectById(1L)).thenReturn(pending);
        PeerReviewAssignment other = assignment(2L, 1L, 5L, 3L, false, PeerReviewAssignment.SUBMITTED);
        other.setScore(new BigDecimal("90"));
        when(assignmentMapper.selectList(any())).thenReturn(List.of(other));
        when(submissionService.listByIds(any())).thenReturn(List.of(submission(1L, 3L, "90")));
        when(rubricService.listByTask(7L)).thenReturn(List.of());
        PeerReviewSubmitDTO dto = submitDto("40", "太短");
        dto.setTimeSpentSeconds(20);

        PeerReviewVOs.AssignmentVO vo = service.submit(7L, 1L, dto, student);

        assertEquals(PeerReviewAssignment.SUBMITTED, vo.getStatus());
        ArgumentCaptor<PeerReviewFlag> captor = ArgumentCaptor.forClass(PeerReviewFlag.class);
        verify(flagMapper, org.mockito.Mockito.times(3)).insert(captor.capture());
        assertTrue(captor.getAllValues().stream()
                .anyMatch(flag -> PeerReviewFlag.DEVIATION.equals(flag.getFlagType())));
        assertTrue(captor.getAllValues().stream()
                .anyMatch(flag -> PeerReviewFlag.TOO_SHORT.equals(flag.getFlagType())));
        assertTrue(captor.getAllValues().stream()
                .anyMatch(flag -> PeerReviewFlag.TOO_FAST.equals(flag.getFlagType())));
    }

    @Test
    @DisplayName("作废评价：必须填原因；重复作废幂等")
    void voidAssignment_requiresReasonAndIsIdempotent() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(assignmentMapper.selectById(1L)).thenReturn(
                assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.SUBMITTED));
        assertThrows(BusinessException.class, () -> service.voidAssignment(7L, 1L, " ", teacher));

        service.voidAssignment(7L, 1L, "评分与量规明显不符", teacher);
        verify(assignmentMapper).updateById(any(PeerReviewAssignment.class));

        PeerReviewAssignment voided = assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.VOIDED);
        when(assignmentMapper.selectById(1L)).thenReturn(voided);
        service.voidAssignment(7L, 1L, "再次作废", teacher);
        verify(assignmentMapper, org.mockito.Mockito.times(1)).updateById(any(PeerReviewAssignment.class));
    }

    @Test
    @DisplayName("汇总：中位数 × 参与率，按权重复算；作废/未提交排除")
    void summary_computesWeightedFormativeScore() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(configMapper.selectOne(any())).thenReturn(config(true, "10", "20", 2));
        PeerReviewAssignment self = assignment(1L, 1L, 3L, 3L, true, PeerReviewAssignment.SUBMITTED);
        self.setScore(new BigDecimal("80"));
        PeerReviewAssignment peer1 = assignment(2L, 1L, 4L, 3L, false, PeerReviewAssignment.SUBMITTED);
        peer1.setScore(new BigDecimal("90"));
        PeerReviewAssignment peer2 = assignment(3L, 1L, 5L, 3L, false, PeerReviewAssignment.PENDING);
        PeerReviewAssignment peer3 = assignment(4L, 1L, 6L, 3L, false, PeerReviewAssignment.VOIDED);
        peer3.setScore(new BigDecimal("10"));
        when(assignmentMapper.selectList(any())).thenReturn(List.of(self, peer1, peer2, peer3));
        when(submissionService.listByIds(any())).thenReturn(List.of(submission(1L, 3L, "70")));
        when(userService.listByIds(any())).thenReturn(List.of(user(3L, "张三")));
        when(flagMapper.selectList(any())).thenReturn(List.of());

        PeerReviewVOs.SummaryVO vo = service.summary(7L, teacher);

        assertEquals(4, vo.getTotalAssignments());
        assertEquals(2, vo.getSubmittedAssignments());
        assertEquals(1, vo.getPendingAssignments());
        assertEquals(1, vo.getVoidedAssignments());
        assertEquals(0, vo.getParticipationRate().compareTo(new BigDecimal("50")));
        PeerReviewVOs.SummaryItemVO item = vo.getItems().get(0);
        assertEquals(0, item.getSelfScore().compareTo(new BigDecimal("80")));
        assertEquals(0, item.getPeerScore().compareTo(new BigDecimal("45")));
        assertEquals(0, item.getWeightedScore().compareTo(new BigDecimal("66.00")));
    }

    @Test
    @DisplayName("汇总：教师分未出时加权分为空，不冒充 0")
    void summary_withoutTeacherScoreLeavesWeightedNull() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(configMapper.selectOne(any())).thenReturn(config(true, "0", "20", 2));
        when(assignmentMapper.selectList(any())).thenReturn(List.of(
                assignment(2L, 1L, 4L, 3L, false, PeerReviewAssignment.SUBMITTED)));
        Submission ungraded = submission(1L, 3L, null);
        when(submissionService.listByIds(any())).thenReturn(List.of(ungraded));
        when(userService.listByIds(any())).thenReturn(List.of(user(3L, "张三")));
        when(flagMapper.selectList(any())).thenReturn(List.of());

        PeerReviewVOs.SummaryVO vo = service.summary(7L, teacher);

        assertNull(vo.getItems().get(0).getWeightedScore());
    }

    @Test
    @DisplayName("质量标记查询：无分派返回空；有分派按分派返回")
    void flags_readsFlags() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(assignmentMapper.selectList(any())).thenReturn(List.of());
        assertTrue(service.flags(7L, teacher).isEmpty());

        when(assignmentMapper.selectList(any())).thenReturn(List.of(
                assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.SUBMITTED)));
        PeerReviewFlag flag = new PeerReviewFlag();
        flag.setAssignmentId(1L);
        flag.setFlagType(PeerReviewFlag.TOO_FAST);
        flag.setDetail("评价耗时少于 60 秒");
        when(flagMapper.selectList(any())).thenReturn(List.of(flag));
        assertEquals(PeerReviewFlag.TOO_FAST, service.flags(7L, teacher).get(0).getFlagType());
    }

    @Test
    @DisplayName("任务不存在 404；非 Long 主体 401")
    void requireTaskAndPrincipal() {
        when(taskService.getById(99L)).thenReturn(null);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.getConfig(99L, teacher));
        assertEquals(ApiCode.NOT_FOUND, ex.getCode());

        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(configMapper.selectOne(any())).thenReturn(config(true, "0", "10", 2));
        Authentication stringPrincipal = new UsernamePasswordAuthenticationToken("bad", "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
        assertThrows(BusinessException.class, () -> service.listMine(7L, stringPrincipal));
    }

    private PeerReviewSubmitDTO submitDto(String score, String comment) {
        PeerReviewSubmitDTO dto = new PeerReviewSubmitDTO();
        dto.setScore(score == null ? null : new BigDecimal(score));
        dto.setComment(comment);
        return dto;
    }

    @Test
    @DisplayName("保存配置：空 DTO 拒绝；已有配置走更新而不是新增")
    void saveConfig_nullAndUpdatePath() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        assertThrows(BusinessException.class, () -> service.saveConfig(7L, null, teacher));

        when(configMapper.selectOne(any())).thenReturn(config(false, "0", "0", 2));
        PeerReviewConfigDTO dto = configDto(true, "20", "30", 2);
        PeerReviewVOs.ConfigVO vo = service.saveConfig(7L, dto, teacher);
        assertEquals(0, vo.getTeacherWeight().compareTo(new BigDecimal("50")));
        verify(configMapper).updateById(any(PeerReviewConfig.class));
        verify(configMapper, never()).insert(any(PeerReviewConfig.class));
    }

    @Test
    @DisplayName("分配：只开自评且人数为空时按默认 2，单份提交也可分配")
    void generate_selfOnlyWithNullReviewerCount() {
        PeerReviewConfig cfg = config(true, "10", "0", 2);
        cfg.setReviewerCount(null);
        when(taskService.getById(7L)).thenReturn(task(7L, LocalDateTime.now().minusDays(1)));
        when(configMapper.selectOne(any())).thenReturn(cfg);
        when(submissionService.list(org.mockito.ArgumentMatchers.<Wrapper<Submission>>any()))
                .thenReturn(List.of(submission(1L, 3L, "90")));
        when(assignmentMapper.selectList(any())).thenReturn(List.of());

        assertEquals(1, service.generate(7L, teacher));
        verify(assignmentMapper).insert(any(PeerReviewAssignment.class));
    }

    @Test
    @DisplayName("提交：空 DTO、超满分、超长评语都拒绝，且不落库")
    void submit_rejectsNullScoreRangeAndLongComment() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(configMapper.selectOne(any())).thenReturn(config(true, "0", "10", 2));
        when(assignmentMapper.selectById(1L)).thenReturn(
                assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.PENDING));

        assertThrows(BusinessException.class, () -> service.submit(7L, 1L, null, student));
        assertThrows(BusinessException.class,
                () -> service.submit(7L, 1L, submitDto("101", "评语"), student));
        assertThrows(BusinessException.class,
                () -> service.submit(7L, 1L, submitDto("90", "评语".repeat(600)), student));
        verify(assignmentMapper, never()).updateById(any(PeerReviewAssignment.class));
    }

    @Test
    @DisplayName("汇总：未配置时权重与统计回零，不查异常标记")
    void summary_withoutConfigDefaultsToZero() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(configMapper.selectOne(any())).thenReturn(null);
        when(assignmentMapper.selectList(any())).thenReturn(List.of());

        PeerReviewVOs.SummaryVO vo = service.summary(7L, teacher);

        assertFalse(vo.getEnabled());
        assertEquals(0, vo.getTeacherWeight().compareTo(new BigDecimal("100")));
        assertEquals(0, vo.getParticipationRate().compareTo(BigDecimal.ZERO));
        assertTrue(vo.getItems().isEmpty());
        verify(flagMapper, never()).selectList(any());
    }

    @Test
    @DisplayName("作废：空白原因拒绝，状态保持待评价")
    void voidAssignment_rejectsBlankReason() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(assignmentMapper.selectById(1L)).thenReturn(
                assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.PENDING));

        assertThrows(BusinessException.class, () -> service.voidAssignment(7L, 1L, "  ", teacher));
        verify(assignmentMapper, never()).updateById(any(PeerReviewAssignment.class));
    }

    @Test
    @DisplayName("清空：已有提交评价时拒绝；仅待评价时删除分派、异常与配置")
    void clear_rejectsSubmittedAndDeletesPending() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(assignmentMapper.selectList(any())).thenReturn(List.of(
                assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.SUBMITTED)));
        assertThrows(BusinessException.class, () -> service.clear(7L, teacher));
        verify(assignmentMapper, never()).delete(any());

        when(assignmentMapper.selectList(any())).thenReturn(List.of(
                assignment(2L, 2L, 4L, 3L, false, PeerReviewAssignment.PENDING)));
        assertEquals(1, service.clear(7L, teacher));
        verify(flagMapper).delete(any());
        verify(assignmentMapper).delete(any());
        verify(configMapper).delete(any());
    }

    @Test
    @DisplayName("列表空分派直接返回空，不查提交与用户")
    void listAssignments_emptyShortCircuit() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(assignmentMapper.selectList(any())).thenReturn(List.of());
        assertTrue(service.listAssignments(7L, "PENDING", teacher).isEmpty());
        verify(submissionService, never()).listByIds(any());
    }

    @Test
    @DisplayName("文件地址历史逗号分隔也能解析；空白返回空数组")
    void fileUrls_parseLegacy() {
        when(taskService.getById(7L)).thenReturn(task(7L, null));
        when(assignmentMapper.selectList(any())).thenReturn(List.of(
                assignment(1L, 1L, 4L, 3L, false, PeerReviewAssignment.PENDING)));
        Submission legacy = submission(1L, 3L, "90");
        legacy.setFileUrls("/uploads/a.pdf,/uploads/b.pdf");
        when(submissionService.listByIds(any())).thenReturn(List.of(legacy));
        when(rubricService.listByTask(7L)).thenReturn(List.of());
        when(userService.listByIds(any())).thenReturn(List.of(user(3L, "张三"), user(4L, "李四")));
        assertEquals(2, service.listAssignments(7L, null, teacher).get(0).getFileUrls().size());

        legacy.setFileUrls(" ");
        assertEquals(0, service.listAssignments(7L, null, teacher).get(0).getFileUrls().size());
    }
}
