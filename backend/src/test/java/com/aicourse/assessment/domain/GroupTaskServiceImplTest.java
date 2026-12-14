package com.aicourse.assessment.domain;

import com.aicourse.assessment.model.command.GroupTaskGradeDTO;
import com.aicourse.assessment.model.command.GroupTaskSaveDTO;
import com.aicourse.assessment.model.command.GroupTaskSubmissionDTO;
import com.aicourse.course.model.CourseGroup;
import com.aicourse.course.model.CourseGroupMember;
import com.aicourse.assessment.model.GroupTask;
import com.aicourse.assessment.model.GroupTaskSubmission;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.CourseGroupMapper;
import com.aicourse.course.infrastructure.CourseGroupMemberMapper;
import com.aicourse.assessment.infrastructure.GroupTaskMapper;
import com.aicourse.assessment.infrastructure.GroupTaskSubmissionMapper;
import com.aicourse.identity.infrastructure.UserMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent;
import com.aicourse.learning.domain.ClassroomActivityNotifier;
import com.aicourse.assessment.model.GroupTaskVOs;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GroupTaskServiceImplTest {

    @Mock private GroupTaskMapper taskMapper;
    @Mock private GroupTaskSubmissionMapper submissionMapper;
    @Mock private CourseGroupMapper groupMapper;
    @Mock private CourseGroupMemberMapper groupMemberMapper;
    @Mock private UserMapper userMapper;
    @Mock private CourseAccessControl courseAccessControl;
    @Mock private ClassroomActivityNotifier activityNotifier;
    @Mock private GradeAutoRecalcComponent gradeAutoRecalc;

    private GroupTaskServiceImpl service;
    private final List<GroupTask> tasks = new ArrayList<>();
    private final List<GroupTaskSubmission> submissions = new ArrayList<>();
    private final AtomicLong taskId = new AtomicLong(0);
    private final AtomicLong submissionId = new AtomicLong(0);

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), GroupTask.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                GroupTaskSubmission.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), CourseGroup.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                CourseGroupMember.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), User.class);
        service = new GroupTaskServiceImpl(taskMapper, submissionMapper, groupMapper, groupMemberMapper,
                userMapper, courseAccessControl, activityNotifier, gradeAutoRecalc);
        tasks.clear();
        submissions.clear();
        when(taskMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(tasks));
        when(taskMapper.selectById(any())).thenAnswer(inv -> tasks.stream()
                .filter(t -> t.getId().equals(inv.getArgument(0))).findFirst().orElse(null));
        when(taskMapper.insert(any(GroupTask.class))).thenAnswer(inv -> {
            GroupTask task = inv.getArgument(0);
            task.setId(taskId.incrementAndGet());
            tasks.add(task);
            return 1;
        });
        when(submissionMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(submissions));
        when(submissionMapper.selectById(any())).thenAnswer(inv -> submissions.stream()
                .filter(s -> s.getId().equals(inv.getArgument(0))).findFirst().orElse(null));
        when(submissionMapper.selectOne(any())).thenAnswer(inv -> submissions.stream().findFirst().orElse(null));
        when(submissionMapper.insert(any(GroupTaskSubmission.class))).thenAnswer(inv -> {
            GroupTaskSubmission submission = inv.getArgument(0);
            submission.setId(submissionId.incrementAndGet());
            submissions.add(submission);
            return 1;
        });
        when(groupMapper.selectCount(any())).thenReturn(2L);
        when(groupMapper.selectById(any())).thenReturn(group(1L, 10L, "第1组"));
        when(groupMemberMapper.selectCount(any())).thenReturn(3L);
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(user(2L, "张三")));
    }

    @Test
    @DisplayName("新建分组任务：默认草稿、满分 100")
    void create_defaultsToDraftAndHundred() {
        GroupTaskSaveDTO dto = new GroupTaskSaveDTO();
        dto.setTitle("  项目调研  ");
        GroupTaskVOs.TaskVO vo = service.create(10L, dto,
                new UsernamePasswordAuthenticationToken(20L, null));
        assertEquals("项目调研", vo.getTitle());
        assertEquals("DRAFT", vo.getStatus());
        assertEquals(new BigDecimal("100.00"), vo.getMaxScore());
        assertEquals(2, vo.getGroupCount());
    }

    @Test
    @DisplayName("发布分组任务：草稿转已发布并通知课程学生")
    void publish_notifiesStudents() {
        GroupTask task = task(1L, 10L, "DRAFT", LocalDateTime.now().plusDays(3));
        tasks.add(task);
        GroupTaskVOs.TaskVO vo = service.publish(10L, 1L,
                new UsernamePasswordAuthenticationToken(20L, null));
        assertEquals("PUBLISHED", vo.getStatus());
        verify(activityNotifier).notifyPublished(eq(10L), eq("GROUP_TASK"), eq(1L), eq("分组任务"),
                eq("项目调研"), eq("/student/courses/10/groupTasks"), eq("GROUP_TASK"), eq("GROUP_TASK"));
    }

    @Test
    @DisplayName("学生提交：未分组拒绝")
    void submit_withoutGroupRejected() {
        tasks.add(task(1L, 10L, "PUBLISHED", LocalDateTime.now().plusDays(3)));
        when(groupMemberMapper.selectOne(any())).thenReturn(null);
        GroupTaskSubmissionDTO dto = new GroupTaskSubmissionDTO();
        dto.setContent("成果");
        assertThrows(BusinessException.class, () -> service.submit(10L, 1L, dto, 2L,
                new UsernamePasswordAuthenticationToken(2L, null)));
    }

    @Test
    @DisplayName("学生提交：组员可提交，状态落 SUBMITTED")
    void submit_withGroupCreatesSubmitted() {
        tasks.add(task(1L, 10L, "PUBLISHED", LocalDateTime.now().plusDays(3)));
        when(groupMemberMapper.selectOne(any())).thenReturn(membership(1L, 10L, 2L));
        GroupTaskSubmissionDTO dto = new GroupTaskSubmissionDTO();
        dto.setContent("  小组结论  ");
        GroupTaskVOs.StudentTaskVO vo = service.submit(10L, 1L, dto, 2L,
                new UsernamePasswordAuthenticationToken(2L, null));
        assertEquals("SUBMITTED", vo.getSubmissionStatus());
        assertEquals("小组结论", vo.getContent());
        assertEquals(1, submissions.size());
        assertEquals(2L, submissions.get(0).getSubmittedBy());
        assertTrue(vo.getCanSubmit());
    }

    @Test
    @DisplayName("提交：已过截止时间拒绝")
    void submit_afterDueRejected() {
        tasks.add(task(1L, 10L, "PUBLISHED", LocalDateTime.now().minusMinutes(1)));
        when(groupMemberMapper.selectOne(any())).thenReturn(membership(1L, 10L, 2L));
        GroupTaskSubmissionDTO dto = new GroupTaskSubmissionDTO();
        dto.setContent("成果");
        assertThrows(BusinessException.class, () -> service.submit(10L, 1L, dto, 2L,
                new UsernamePasswordAuthenticationToken(2L, null)));
    }

    @Test
    @DisplayName("评分：超过满分拒绝")
    void grade_overMaxRejected() {
        tasks.add(task(1L, 10L, "PUBLISHED", LocalDateTime.now().plusDays(3)));
        submissions.add(submission(5L, 1L, 10L, 1L, "SUBMITTED"));
        GroupTaskGradeDTO dto = new GroupTaskGradeDTO();
        dto.setScore(new BigDecimal("101"));
        assertThrows(BusinessException.class, () -> service.grade(10L, 1L, 5L, dto,
                new UsernamePasswordAuthenticationToken(20L, null)));
    }

    @Test
    @DisplayName("评分：合法分数落 GRADED")
    void grade_setsGraded() {
        tasks.add(task(1L, 10L, "PUBLISHED", LocalDateTime.now().plusDays(3)));
        submissions.add(submission(5L, 1L, 10L, 1L, "SUBMITTED"));
        GroupTaskGradeDTO dto = new GroupTaskGradeDTO();
        dto.setScore(new BigDecimal("88.5"));
        dto.setFeedback("结构清晰");
        when(groupMemberMapper.selectList(any())).thenReturn(List.of(
                membership(1L, 10L, 2L), membership(1L, 10L, 3L)));
        GroupTaskVOs.GroupSubmissionVO vo = service.grade(10L, 1L, 5L, dto,
                new UsernamePasswordAuthenticationToken(20L, null));
        assertEquals("GRADED", vo.getStatus());
        assertEquals(new BigDecimal("88.5"), vo.getScore());
        assertEquals("第1组", vo.getGroupName());
        verify(gradeAutoRecalc).recalcStudentsAfterCommit(eq(List.of(2L, 3L)), eq(10L));
    }

    @Test
    @DisplayName("修改：已发布任务不允许改")
    void update_publishedRejected() {
        tasks.add(task(1L, 10L, "PUBLISHED", LocalDateTime.now().plusDays(3)));
        GroupTaskSaveDTO dto = new GroupTaskSaveDTO();
        dto.setTitle("改标题");
        assertThrows(BusinessException.class, () -> service.update(10L, 1L, dto,
                new UsernamePasswordAuthenticationToken(20L, null)));
    }

    private GroupTask task(Long id, Long courseId, String status, LocalDateTime dueAt) {
        GroupTask task = new GroupTask();
        task.setId(id);
        task.setCourseId(courseId);
        task.setTitle("项目调研");
        task.setStatus(status);
        task.setDueAt(dueAt);
        task.setMaxScore(new BigDecimal("100.00"));
        return task;
    }

    private GroupTaskSubmission submission(Long id, Long taskId, Long courseId, Long groupId, String status) {
        GroupTaskSubmission submission = new GroupTaskSubmission();
        submission.setId(id);
        submission.setTaskId(taskId);
        submission.setCourseId(courseId);
        submission.setGroupId(groupId);
        submission.setStatus(status);
        submission.setContent("成果");
        submission.setSubmittedBy(2L);
        submission.setSubmittedAt(LocalDateTime.now());
        return submission;
    }

    private CourseGroup group(Long id, Long courseId, String name) {
        CourseGroup group = new CourseGroup();
        group.setId(id);
        group.setCourseId(courseId);
        group.setName(name);
        return group;
    }

    private CourseGroupMember membership(Long groupId, Long courseId, Long studentId) {
        CourseGroupMember member = new CourseGroupMember();
        member.setGroupId(groupId);
        member.setCourseId(courseId);
        member.setStudentId(studentId);
        return member;
    }

    private User user(Long id, String name) {
        User user = new User();
        user.setId(id);
        user.setFullName(name);
        user.setUsername("u" + id);
        return user;
    }
}
