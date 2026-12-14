package com.aicourse.learning.domain;

import com.aicourse.learning.model.ClassroomRushActivity;
import com.aicourse.course.model.Course;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.learning.infrastructure.ClassroomRushActivityMapper;
import com.aicourse.enrollment.infrastructure.CourseEnrollmentMapper;
import com.aicourse.course.infrastructure.CourseMapper;
import com.aicourse.identity.infrastructure.UserMapper;
import com.aicourse.learning.model.ClassroomActivityVOs;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ClassroomActivityServiceImplTest {

    @Mock
    private ClassroomRushActivityMapper rushMapper;
    @Mock
    private CourseMapper courseMapper;
    @Mock
    private CourseEnrollmentMapper enrollmentMapper;
    @Mock
    private UserMapper userMapper;
    @Mock
    private com.aicourse.learning.domain.ClassroomActivityNotifier activityNotifier;
    @Mock
    private Authentication auth;

    private ClassroomActivityServiceImpl service;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                ClassroomRushActivity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                CourseEnrollment.class);
        service = new ClassroomActivityServiceImpl(courseMapper, enrollmentMapper, userMapper, activityNotifier);
        ReflectionTestUtils.setField(service, "baseMapper", rushMapper);
    }

    private Course course(Long teacherId) {
        Course course = new Course();
        course.setId(10L);
        course.setTeacherId(teacherId);
        return course;
    }

    private ClassroomRushActivity rush(Long id, String status, Long winnerId) {
        ClassroomRushActivity activity = new ClassroomRushActivity();
        activity.setId(id);
        activity.setCourseId(10L);
        activity.setQuestion("TCP 第二次握手的标志位？");
        activity.setStatus(status);
        activity.setWinnerId(winnerId);
        activity.setCreatedAt(LocalDateTime.now());
        return activity;
    }

    private void asTeacher() {
        doReturn(Collections.<GrantedAuthority>emptyList()).when(auth).getAuthorities();
    }

    @Test
    @DisplayName("createRush 课程负责人可发起，状态 OPEN")
    void createRush_ok() {
        asTeacher();
        when(courseMapper.selectById(10L)).thenReturn(course(1L));
        when(rushMapper.insert(any(ClassroomRushActivity.class))).thenReturn(1);

        ClassroomActivityVOs.RushVO vo = service.createRush(10L, " 题目 ", 1L, auth);

        assertEquals("题目", vo.getQuestion());
        assertEquals(ClassroomRushActivity.STATUS_OPEN, vo.getStatus());
        verify(rushMapper).insert(any(ClassroomRushActivity.class));
        verify(activityNotifier).notifyPublished(eq(10L), eq("RUSH"), any(), eq("课堂抢答"),
                eq("题目"), eq("/student/courses/10/activities"));
    }

    @Test
    @DisplayName("createRush 非负责人拒绝")
    void createRush_notOwner() {
        asTeacher();
        when(courseMapper.selectById(10L)).thenReturn(course(2L));
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.createRush(10L, "题目", 1L, auth));
        assertEquals(403, ex.getCode());
    }

    @Test
    @DisplayName("buzz 首个条件更新成功者为胜者")
    void buzz_firstWins() {
        ClassroomRushActivity before = rush(1L, ClassroomRushActivity.STATUS_OPEN, null);
        ClassroomRushActivity after = rush(1L, ClassroomRushActivity.STATUS_OPEN, 5L);
        after.setWinnerAt(LocalDateTime.now());
        when(rushMapper.selectById(1L)).thenReturn(before, after);
        when(enrollmentMapper.selectCount(any())).thenReturn(1L);
        when(rushMapper.claim(1L, 5L)).thenReturn(1);
        User user = new User();
        user.setId(5L);
        user.setFullName("张三");
        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of(user));

        ClassroomActivityVOs.RushVO vo = service.buzz(1L, 5L);

        assertEquals(5L, vo.getWinnerId());
        assertEquals("张三", vo.getWinnerName());
        verify(rushMapper).claim(1L, 5L);
    }

    @Test
    @DisplayName("buzz 已被抢到时返回当前胜者，不覆盖")
    void buzz_alreadyWon() {
        ClassroomRushActivity won = rush(1L, ClassroomRushActivity.STATUS_OPEN, 9L);
        when(rushMapper.selectById(1L)).thenReturn(won);
        when(enrollmentMapper.selectCount(any())).thenReturn(1L);
        when(rushMapper.claim(1L, 5L)).thenReturn(0);
        User user = new User();
        user.setId(9L);
        user.setUsername("stu9");
        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of(user));

        ClassroomActivityVOs.RushVO vo = service.buzz(1L, 5L);

        assertEquals(9L, vo.getWinnerId());
        assertEquals("stu9", vo.getWinnerName());
    }

    @Test
    @DisplayName("buzz 未选课拒绝")
    void buzz_notEnrolled() {
        when(rushMapper.selectById(1L)).thenReturn(rush(1L, ClassroomRushActivity.STATUS_OPEN, null));
        when(enrollmentMapper.selectCount(any())).thenReturn(0L);
        BusinessException ex = assertThrows(BusinessException.class, () -> service.buzz(1L, 5L));
        assertEquals(403, ex.getCode());
        verify(rushMapper, never()).claim(anyLong(), anyLong());
    }

    @Test
    @DisplayName("buzz 已结束拒绝")
    void buzz_closed() {
        when(rushMapper.selectById(1L)).thenReturn(rush(1L, ClassroomRushActivity.STATUS_CLOSED, null));
        when(enrollmentMapper.selectCount(any())).thenReturn(1L);
        assertThrows(BusinessException.class, () -> service.buzz(1L, 5L));
    }

    @Test
    @DisplayName("closeRush 负责人结束活动")
    void closeRush_ok() {
        asTeacher();
        when(rushMapper.selectById(1L)).thenReturn(rush(1L, ClassroomRushActivity.STATUS_OPEN, null));
        when(courseMapper.selectById(10L)).thenReturn(course(1L));
        when(rushMapper.updateById(any(ClassroomRushActivity.class))).thenReturn(1);

        ClassroomActivityVOs.RushVO vo = service.closeRush(1L, 1L, auth);

        assertEquals(ClassroomRushActivity.STATUS_CLOSED, vo.getStatus());
        assertNotNull(vo.getClosedAt());
    }

    @Test
    @DisplayName("listRushByCourse 批量回填胜者姓名")
    void listRush_names() {
        asTeacher();
        when(courseMapper.selectById(10L)).thenReturn(course(1L));
        when(rushMapper.selectList(any())).thenReturn(List.of(
                rush(1L, ClassroomRushActivity.STATUS_OPEN, 5L),
                rush(2L, ClassroomRushActivity.STATUS_CLOSED, null)));
        User user = new User();
        user.setId(5L);
        user.setFullName("李四");
        when(userMapper.selectBatchIds(anyCollection())).thenReturn(List.of(user));

        List<ClassroomActivityVOs.RushVO> rows = service.listRushByCourse(10L, 1L, auth);

        assertEquals(2, rows.size());
        assertEquals("李四", rows.get(0).getWinnerName());
        assertNull(rows.get(1).getWinnerName());
    }

    @Test
    @DisplayName("pickRandomStudent 从在读学生中抽取")
    void pickRandom_ok() {
        asTeacher();
        when(courseMapper.selectById(10L)).thenReturn(course(1L));
        CourseEnrollment enrollment = new CourseEnrollment();
        enrollment.setStudentId(5L);
        when(enrollmentMapper.selectList(any())).thenReturn(List.of(enrollment));
        User user = new User();
        user.setId(5L);
        user.setFullName("王五");
        user.setUsername("stu5");
        user.setStudentId("2024001");
        when(userMapper.selectById(5L)).thenReturn(user);

        ClassroomActivityVOs.RandomStudentVO vo = service.pickRandomStudent(10L, 1L, auth);

        assertEquals(5L, vo.getStudentId());
        assertEquals("王五", vo.getName());
        assertEquals("2024001", vo.getStudentNo());
    }

    @Test
    @DisplayName("pickRandomStudent 无在读学生拒绝")
    void pickRandom_empty() {
        asTeacher();
        when(courseMapper.selectById(10L)).thenReturn(course(1L));
        when(enrollmentMapper.selectList(any())).thenReturn(List.of());
        assertThrows(BusinessException.class, () -> service.pickRandomStudent(10L, 1L, auth));
    }
}
