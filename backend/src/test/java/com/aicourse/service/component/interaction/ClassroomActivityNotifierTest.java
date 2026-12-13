package com.aicourse.service.component.interaction;

import com.aicourse.course.model.Course;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.enrollment.infrastructure.CourseEnrollmentMapper;
import com.aicourse.course.infrastructure.CourseMapper;
import com.aicourse.service.NotificationService;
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

import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ClassroomActivityNotifierTest {

    @Mock private NotificationService notificationService;
    @Mock private CourseEnrollmentMapper enrollmentMapper;
    @Mock private CourseMapper courseMapper;

    private ClassroomActivityNotifier notifier;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), CourseEnrollment.class);
        notifier = new ClassroomActivityNotifier(notificationService, enrollmentMapper, courseMapper);
    }

    private CourseEnrollment enrollment(Long studentId) {
        CourseEnrollment row = new CourseEnrollment();
        row.setStudentId(studentId);
        return row;
    }

    @Test
    @DisplayName("发布通知：一次批量发送给全部在读学生，带活动级幂等键")
    void notifyPublished_batchesStudents() {
        when(enrollmentMapper.selectList(any())).thenReturn(List.of(enrollment(2L), enrollment(3L), enrollment(2L)));
        Course course = new Course();
        course.setName("计算机网络");
        when(courseMapper.selectById(10L)).thenReturn(course);

        notifier.notifyPublished(10L, "SIGN_IN", 9L, "课堂签到", "第3章签到",
                "/student/sign-in/9");

        verify(notificationService).batchSendNotifications(
                eq(List.of(2L, 3L)),
                eq("课堂签到已开始"),
                eq("《计算机网络》课堂签到：第3章签到，请尽快参与。"),
                eq("COURSE"),
                eq("CLASSROOM_ACTIVITY"),
                eq("HIGH"),
                eq("/student/sign-in/9"),
                isNull(),
                eq("CLASSROOM_ACTIVITY:SIGN_IN:9"));
    }

    @Test
    @DisplayName("发布通知：课程无在读学生不发送")
    void notifyPublished_skipsEmptyCourse() {
        when(enrollmentMapper.selectList(any())).thenReturn(List.of());

        notifier.notifyPublished(10L, "VOTE", 9L, "课堂投票", "主题",
                "/student/courses/10/activities");

        verifyNoInteractions(notificationService);
        verifyNoInteractions(courseMapper);
    }
}
