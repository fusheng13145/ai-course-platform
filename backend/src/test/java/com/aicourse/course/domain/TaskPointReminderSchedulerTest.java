package com.aicourse.course.domain;

import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.ChapterItemProgress;
import com.aicourse.course.model.Course;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.course.infrastructure.ChapterItemProgressMapper;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.infrastructure.CourseMapper;
import com.aicourse.communication.domain.NotificationService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 任务点未完成提醒：只提醒仍有未完成任务点的在册学生，且每课程每天一条（通知表幂等键）。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TaskPointReminderSchedulerTest {

    @Mock private ChapterItemMapper itemMapper;
    @Mock private ChapterItemProgressMapper progressMapper;
    @Mock private CourseEnrollmentService enrollmentService;
    @Mock private CourseMapper courseMapper;
    @Mock private NotificationService notificationService;

    private TaskPointReminderScheduler scheduler;

    @BeforeEach
    void setUp() {
        // 纯 Mockito 环境里 LambdaQueryWrapper 需要实体 TableInfo 才能解析列名
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ChapterItem.class);
        TableInfoHelper.initTableInfo(assistant, ChapterItemProgress.class);
        TableInfoHelper.initTableInfo(assistant, CourseEnrollment.class);
        scheduler = new TaskPointReminderScheduler(itemMapper, progressMapper, enrollmentService,
                courseMapper, notificationService);
        ReflectionTestUtils.setField(scheduler, "enabled", true);
    }

    @Test
    @DisplayName("只提醒仍有未完成任务点的学生，内容带课程名与差额")
    void remindsOnlyStudentsWithUnfinishedItems() {
        when(itemMapper.selectList(ArgumentMatchers.<Wrapper<ChapterItem>>any()))
                .thenReturn(List.of(item(11L, 3L), item(12L, 3L)));
        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any()))
                .thenReturn(List.of(enrollment(101L), enrollment(102L)));
        // 101 已完成 1 个，102 一个都没完成
        when(progressMapper.selectList(ArgumentMatchers.<Wrapper<ChapterItemProgress>>any()))
                .thenReturn(List.of(progress(101L, 11L)));
        Course course = new Course();
        course.setId(3L);
        course.setName("计算机网络");
        when(courseMapper.selectById(3L)).thenReturn(course);

        scheduler.remindUnfinishedTaskPoints();

        verify(notificationService).sendNotification(eq(101L), eq("任务点未完成"),
                org.mockito.ArgumentMatchers.argThat(content -> content.contains("计算机网络")
                        && content.contains("1 个任务点")),
                eq("COURSE"), eq("TASK_POINT_REMINDER"), eq("MEDIUM"),
                eq("/student/courses/3"), org.mockito.ArgumentMatchers.isNull(), eq(3L), eq("COURSE"),
                anyString());
        verify(notificationService).sendNotification(eq(102L), eq("任务点未完成"),
                org.mockito.ArgumentMatchers.argThat(content -> content.contains("2 个任务点")),
                eq("COURSE"), eq("TASK_POINT_REMINDER"), eq("MEDIUM"),
                eq("/student/courses/3"), org.mockito.ArgumentMatchers.isNull(), eq(3L), eq("COURSE"),
                anyString());
    }

    @Test
    @DisplayName("全部任务点已完成的学生不打扰")
    void completedStudentNotReminded() {
        when(itemMapper.selectList(ArgumentMatchers.<Wrapper<ChapterItem>>any()))
                .thenReturn(List.of(item(11L, 3L)));
        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any()))
                .thenReturn(List.of(enrollment(101L)));
        when(progressMapper.selectList(ArgumentMatchers.<Wrapper<ChapterItemProgress>>any()))
                .thenReturn(List.of(progress(101L, 11L)));

        scheduler.remindUnfinishedTaskPoints();

        verify(notificationService, never()).sendNotification(anyLong(), anyString(), anyString(),
                anyString(), anyString(), anyString(), anyString(), any(), any(), any(), anyString());
    }

    @Test
    @DisplayName("同一课程每天同一幂等键：重复扫描不产生第二条（键含课程与日期）")
    void dedupeKeyIsDailyPerCourse() {
        when(itemMapper.selectList(ArgumentMatchers.<Wrapper<ChapterItem>>any()))
                .thenReturn(List.of(item(11L, 3L)));
        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any()))
                .thenReturn(List.of(enrollment(101L)));
        when(progressMapper.selectList(ArgumentMatchers.<Wrapper<ChapterItemProgress>>any()))
                .thenReturn(List.of());

        scheduler.remindUnfinishedTaskPoints();
        scheduler.remindUnfinishedTaskPoints();

        verify(notificationService, times(2)).sendNotification(eq(101L), anyString(), anyString(),
                anyString(), anyString(), anyString(), anyString(), any(), any(), any(),
                org.mockito.ArgumentMatchers.argThat(key -> key.startsWith("TASK_POINT_REMIND:3:")));
    }

    @Test
    @DisplayName("开关关闭时不扫表、不发通知")
    void disabledDoesNothing() {
        ReflectionTestUtils.setField(scheduler, "enabled", false);

        scheduler.remindUnfinishedTaskPoints();

        verify(itemMapper, never()).selectList(ArgumentMatchers.<Wrapper<ChapterItem>>any());
    }

    private static ChapterItem item(Long id, Long courseId) {
        ChapterItem item = new ChapterItem();
        item.setId(id);
        item.setCourseId(courseId);
        item.setIsTaskPoint(true);
        item.setIsPublished(true);
        return item;
    }

    private static CourseEnrollment enrollment(Long studentId) {
        CourseEnrollment enrollment = new CourseEnrollment();
        enrollment.setCourseId(3L);
        enrollment.setStudentId(studentId);
        enrollment.setIsActive(true);
        enrollment.setApprovalStatus("APPROVED");
        return enrollment;
    }

    private static ChapterItemProgress progress(Long studentId, Long itemId) {
        ChapterItemProgress progress = new ChapterItemProgress();
        progress.setStudentId(studentId);
        progress.setItemId(itemId);
        progress.setCourseId(3L);
        progress.setCompleted(true);
        return progress;
    }
}
