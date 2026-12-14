package com.aicourse.communication.domain;

import com.aicourse.communication.api.AnnouncementController;
import com.aicourse.communication.model.NoticeVOs;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.identity.model.AdminClass;
import com.aicourse.communication.model.Announcement;
import com.aicourse.communication.model.AnnouncementAttachment;
import com.aicourse.communication.model.AnnouncementRead;
import com.aicourse.course.model.Course;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.course.model.Task;
import com.aicourse.enrollment.model.TeachingClass;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.identity.infrastructure.AdminClassMapper;
import com.aicourse.communication.infrastructure.AnnouncementAttachmentMapper;
import com.aicourse.communication.infrastructure.AnnouncementReadMapper;
import com.aicourse.enrollment.infrastructure.TeachingClassMapper;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.communication.domain.NotificationService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.assessment.domain.ExamPaperService;
import com.aicourse.identity.domain.UserService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 公告服务单测（WP8，V16）。
 *
 * <p>判据（拆包方案 WP8 验收 1/2/4 的服务层部分）：扇出条数 = 受众去重人数；
 * 非受众读详情 403、不存在 404；多目标 / 空标题发布被拒；无归属用户列表为空页。
 * 发布端 ACL（验收 4）在 AnnouncementController，由其切片测试覆盖。</p>
 */
class AnnouncementServiceImplTest {

    private CourseService courseService;
    private CourseEnrollmentService enrollmentService;
    private UserService userService;
    private NotificationService notificationService;
    private TaskService taskService;
    private ExamPaperService examPaperService;
    private TeachingClassMapper teachingClassMapper;
    private AdminClassMapper adminClassMapper;
    private AnnouncementAttachmentMapper attachmentMapper;
    private AnnouncementReadMapper readMapper;
    private AnnouncementServiceImpl service;
    private Map<Serializable, Announcement> rows;

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "");
        TableInfoHelper.initTableInfo(assistant, Announcement.class);
        TableInfoHelper.initTableInfo(assistant, Course.class);
        TableInfoHelper.initTableInfo(assistant, CourseEnrollment.class);
        TableInfoHelper.initTableInfo(assistant, User.class);
        TableInfoHelper.initTableInfo(assistant, TeachingClass.class);
        TableInfoHelper.initTableInfo(assistant, AdminClass.class);
        TableInfoHelper.initTableInfo(assistant, AnnouncementAttachment.class);
        TableInfoHelper.initTableInfo(assistant, AnnouncementRead.class);
    }

    @BeforeEach
    void setUp() {
        courseService = mock(CourseService.class);
        enrollmentService = mock(CourseEnrollmentService.class);
        userService = mock(UserService.class);
        notificationService = mock(NotificationService.class);
        taskService = mock(TaskService.class);
        examPaperService = mock(ExamPaperService.class);
        teachingClassMapper = mock(TeachingClassMapper.class);
        adminClassMapper = mock(AdminClassMapper.class);
        attachmentMapper = mock(AnnouncementAttachmentMapper.class);
        readMapper = mock(AnnouncementReadMapper.class);
        rows = new HashMap<>();
        // 单测无 Spring 上下文：save/getById 改由内存承接（扇出与可见性才是被测面）
        service = new AnnouncementServiceImpl(courseService, enrollmentService, userService,
                notificationService, taskService, examPaperService, teachingClassMapper, adminClassMapper, attachmentMapper, readMapper) {
            @Override
            public boolean save(Announcement entity) {
                entity.setId(100L);
                rows.put(100L, entity);
                return true;
            }

            @Override
            public Announcement getById(Serializable id) {
                return rows.get(id);
            }

            @Override
            public boolean updateById(Announcement entity) {
                rows.put(entity.getId(), entity);
                return true;
            }
        };
    }

    private CourseEnrollment enrollment(Long studentId) {
        CourseEnrollment enrollment = new CourseEnrollment();
        enrollment.setStudentId(studentId);
        enrollment.setCourseId(3L);
        enrollment.setApprovalStatus("APPROVED");
        enrollment.setIsActive(true);
        return enrollment;
    }

    private void stubEmptyScope(Long userId) {
        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any())).thenReturn(List.of());
        when(courseService.list(ArgumentMatchers.<Wrapper<Course>>any())).thenReturn(List.of());
        when(teachingClassMapper.selectList(ArgumentMatchers.<Wrapper<TeachingClass>>any()))
                .thenReturn(List.of());
        when(userService.getById(userId)).thenReturn(null);
        when(adminClassMapper.selectList(ArgumentMatchers.<Wrapper<AdminClass>>any())).thenReturn(List.of());
    }

    @Test
    @DisplayName("已读回执：应读=受众∪发布人，已读只算受众内的行，未读名单按ID升序")
    void readStatsCountsAudienceAndUnreadNames() {
        Announcement announcement = new Announcement();
        announcement.setId(100L);
        announcement.setCourseId(3L);
        announcement.setPublisherId(9L);
        announcement.setStatus(Announcement.STATUS_PUBLISHED);
        rows.put(100L, announcement);

        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any()))
                .thenReturn(List.of(enrollment(1L), enrollment(2L)));
        Course course = new Course();
        course.setId(3L);
        course.setTeacherId(3L);
        when(courseService.getById(3L)).thenReturn(course);

        AnnouncementRead read = new AnnouncementRead();
        read.setAnnouncementId(100L);
        read.setUserId(1L);
        read.setReadAt(LocalDateTime.now());
        AnnouncementRead outsider = new AnnouncementRead();
        outsider.setAnnouncementId(100L);
        outsider.setUserId(999L); // 非受众：不得计入分子
        when(readMapper.selectList(ArgumentMatchers.any())).thenReturn(List.of(read, outsider));

        User s1 = new User();
        s1.setId(1L);
        s1.setFullName("张三");
        User s2 = new User();
        s2.setId(2L);
        s2.setFullName("李四");
        User teacher = new User();
        teacher.setId(3L);
        teacher.setFullName("王老师");
        User publisher = new User();
        publisher.setId(9L);
        publisher.setFullName("赵老师");
        when(userService.listByIds(ArgumentMatchers.any())).thenReturn(List.of(s1, s2, teacher, publisher));

        com.aicourse.communication.model.NoticeVOs.AnnouncementReadStatsVO stats = service.readStats(100L);

        // 受众 = 学生1、2 + 教师3 + 发布人9 = 4；已读 = 1（学生1）；未读 = 2、3、9
        assertThat(stats.getAudienceCount()).isEqualTo(4);
        assertThat(stats.getReadCount()).isEqualTo(1);
        assertThat(stats.getUnreadCount()).isEqualTo(3);
        assertThat(stats.getUnreadUsers()).extracting(com.aicourse.communication.model.NoticeVOs.AnnouncementReaderVO::getUserId)
                .containsExactly(2L, 3L, 9L);
        assertThat(stats.getUnreadUsers()).extracting(com.aicourse.communication.model.NoticeVOs.AnnouncementReaderVO::getName)
                .containsExactly("李四", "王老师", "赵老师");
        assertThat(stats.getReadUsers()).extracting(com.aicourse.communication.model.NoticeVOs.AnnouncementReaderVO::getName)
                .containsExactly("张三");
    }

    @Test
    @DisplayName("已读回执：公告不存在抛 404")
    void readStatsNotFound() {
        assertThatThrownBy(() -> service.readStats(404L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("公告不存在");
    }

    @Test
    @DisplayName("事务内发布：扇出推迟到提交后；回滚则公告与通知一起不落")
    void publishDefersFanOutUntilCommit() {
        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any()))
                .thenReturn(List.of(enrollment(1L)));
        Course course = new Course();
        course.setId(3L);
        course.setTeacherId(3L);
        when(courseService.getById(3L)).thenReturn(course);

        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization();
        try {
            service.publish(3L, null, null, "开学通知", "下周开课", 2L, Announcement.ROLE_TEACHER);

            // 提交前不扇出：此时回滚，收件箱不会出现幽灵公告通知
            verify(notificationService, never()).batchSendNotifications(any(), anyString(), anyString(),
                    anyString(), anyString(), anyString(), anyString(), anyString(), anyString());

            org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations()
                    .forEach(org.springframework.transaction.support.TransactionSynchronization::afterCommit);

            verify(notificationService).batchSendNotifications(any(), eq("开学通知"), anyString(),
                    eq("ANNOUNCEMENT"), anyString(), anyString(), anyString(), anyString(),
                    eq("ANNOUNCEMENT:100"));
        } finally {
            org.springframework.transaction.support.TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("课程公告：受众 = 选课学生 ∪ 课程教师 ∪ 发布人，去重后一次扇出")
    void publishFansOutToDeduplicatedAudience() {
        // 学生 1、2 选课；学生 1 重复出现（多选课记录）；教师 3；发布人 2
        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any()))
                .thenReturn(List.of(enrollment(1L), enrollment(2L), enrollment(1L)));
        Course course = new Course();
        course.setId(3L);
        course.setTeacherId(3L);
        when(courseService.getById(3L)).thenReturn(course);

        service.publish(3L, null, null, "开学通知", "下周开课", 2L, Announcement.ROLE_TEACHER);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Long>> idsCaptor = ArgumentCaptor.forClass(List.class);
        verify(notificationService).batchSendNotifications(idsCaptor.capture(),
                eq("开学通知"), anyString(), eq("ANNOUNCEMENT"), anyString(), anyString(),
                anyString(), anyString(), anyString());
        // 去重后 = {1, 2, 3} ∪ 发布人 2 → 恰好 3 人（验收 1：扇出条数 = 去重人数）
        assertThat(idsCaptor.getValue()).containsExactlyInAnyOrder(1L, 2L, 3L);
    }

    @Test
    @DisplayName("教学班公告：受众 = 班成员 ∪ 主讲")
    void publishToTeachingClass() {
        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any()))
                .thenReturn(List.of(enrollment(1L)));
        TeachingClass tc = new TeachingClass();
        tc.setId(8L);
        tc.setLeadTeacherId(7L);
        when(teachingClassMapper.selectById(8L)).thenReturn(tc);

        service.publish(null, 8L, null, "测验提醒", "周五小测", 7L, Announcement.ROLE_TEACHER);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Long>> idsCaptor = ArgumentCaptor.forClass(List.class);
        verify(notificationService).batchSendNotifications(idsCaptor.capture(),
                anyString(), anyString(), eq("ANNOUNCEMENT"), anyString(), anyString(),
                anyString(), anyString(), anyString());
        assertThat(idsCaptor.getValue()).containsExactlyInAnyOrder(1L, 7L);
    }

    @Test
    @DisplayName("行政班公告：受众 = 班学生 ∪ 班主任")
    void publishToAdminClass() {
        User student = new User();
        student.setId(5L);
        student.setAdminClassId(6L);
        student.setIsActive(true);
        when(userService.list(ArgumentMatchers.<Wrapper<User>>any())).thenReturn(List.of(student));
        AdminClass adminClass = new AdminClass();
        adminClass.setId(6L);
        adminClass.setAdvisorTeacherId(9L);
        when(adminClassMapper.selectById(6L)).thenReturn(adminClass);

        service.publish(null, null, 6L, "班会通知", "周三班会", 9L, Announcement.ROLE_ADVISOR);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Long>> idsCaptor = ArgumentCaptor.forClass(List.class);
        verify(notificationService).batchSendNotifications(idsCaptor.capture(),
                anyString(), anyString(), eq("ANNOUNCEMENT"), anyString(), anyString(),
                anyString(), anyString(), anyString());
        assertThat(idsCaptor.getValue()).containsExactlyInAnyOrder(5L, 9L);
    }

    @Test
    @DisplayName("多目标发布被拒（400）；空标题被拒；无扇出")
    void rejectsInvalidPublish() {
        assertThatThrownBy(() -> service.publish(3L, 8L, null, "t", "c", 1L, Announcement.ROLE_TEACHER))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ApiCode.BAD_REQUEST));
        assertThatThrownBy(() -> service.publish(3L, null, null, "  ", "c", 1L, Announcement.ROLE_TEACHER))
                .isInstanceOf(BusinessException.class);
        verify(notificationService, never()).batchSendNotifications(any(), anyString(), anyString(),
                anyString(), anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("详情：不存在 404；非受众 403；受众 200")
    void getVisibleEnforcesAudience() {
        assertThatThrownBy(() -> service.getVisible(404L, 1L))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ApiCode.NOT_FOUND));

        Announcement announcement = new Announcement();
        announcement.setId(7L);
        announcement.setCourseId(3L);
        rows.put(7L, announcement);

        // 用户 11：选课在课程 5（含教学班 2），不在课程 3 → 403
        CourseEnrollment other = new CourseEnrollment();
        other.setStudentId(11L);
        other.setCourseId(5L);
        other.setTeachingClassId(2L);
        other.setApprovalStatus("APPROVED");
        other.setIsActive(true);
        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any()))
                .thenReturn(List.of(other));
        when(courseService.list(ArgumentMatchers.<Wrapper<Course>>any())).thenReturn(List.of());
        when(teachingClassMapper.selectList(ArgumentMatchers.<Wrapper<TeachingClass>>any()))
                .thenReturn(List.of());
        when(userService.getById(11L)).thenReturn(null);
        when(adminClassMapper.selectList(ArgumentMatchers.<Wrapper<AdminClass>>any()))
                .thenReturn(List.of());
        assertThatThrownBy(() -> service.getVisible(7L, 11L))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getCode()).isEqualTo(ApiCode.FORBIDDEN));

        // 受众（课程 3 的负责教师）→ 可读
        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any()))
                .thenReturn(List.of());
        Course owned = new Course();
        owned.setId(3L);
        when(courseService.list(ArgumentMatchers.<Wrapper<Course>>any())).thenReturn(List.of(owned));
        assertThat(service.getVisible(7L, 3L).getId()).isEqualTo(7L);
    }

    @Test
    @DisplayName("列表：无任何归属的用户得到空页，而不是全表")
    void pageVisibleEmptyScopeReturnsEmptyPage() {
        stubEmptyScope(42L);

        Page<Announcement> result = (Page<Announcement>) service.pageVisible(1, 10, 42L);
        assertThat(result.getRecords()).isEmpty();
        assertThat(result.getTotal()).isZero();
    }

    @Test
    @DisplayName("定时发布：未来时间落 SCHEDULED 且不扇出，到点前对受众不可见")
    void publishFutureSchedulesWithoutFanOut() {
        Announcement saved = service.publish(3L, null, null, "定时通知", "明天见", 2L,
                Announcement.ROLE_TEACHER, LocalDateTime.now().plusHours(2), true);

        assertThat(saved.getStatus()).isEqualTo(Announcement.STATUS_SCHEDULED);
        assertThat(saved.getPinned()).isTrue();
        assertThat(saved.getPublishAt()).isAfter(LocalDateTime.now());
        verify(notificationService, never()).batchSendNotifications(any(), anyString(), anyString(),
                anyString(), anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("编辑/置顶/撤回：写回标题正文、置顶排序位，撤回清理公告通知")
    void editPinWithdrawLifecycle() {
        Announcement row = new Announcement();
        row.setId(7L);
        row.setPublisherId(2L);
        row.setStatus(Announcement.STATUS_PUBLISHED);
        row.setPinned(false);
        row.setTitle("旧标题");
        row.setContent("旧正文");
        rows.put(7L, row);

        Announcement edited = service.updateContent(7L, "新标题", "新正文", 8L);
        assertThat(edited.getTitle()).isEqualTo("新标题");
        assertThat(edited.getUpdatedBy()).isEqualTo(8L);

        Announcement pinned = service.setPinned(7L, true, 8L);
        assertThat(pinned.getPinned()).isTrue();

        Announcement withdrawn = service.withdraw(7L, 8L);
        assertThat(withdrawn.getStatus()).isEqualTo(Announcement.STATUS_WITHDRAWN);
        assertThat(withdrawn.getWithdrawnBy()).isEqualTo(8L);
        assertThat(withdrawn.getWithdrawnAt()).isNotNull();
        verify(notificationService).deleteByDedupeKey("ANNOUNCEMENT:7");
    }

    @Test
    @DisplayName("发布附件：按顺序落 2 条附件，非 /uploads 地址拒绝")
    void publishPersistsAttachments() {
        AnnouncementAttachment first = new AnnouncementAttachment();
        first.setFileName("课件.pdf");
        first.setFileUrl("/uploads/lesson.pdf");
        first.setFileSize(1024L);
        AnnouncementAttachment second = new AnnouncementAttachment();
        second.setFileName("说明.txt");
        second.setFileUrl("/uploads/readme.txt");
        second.setFileSize(10L);

        Announcement saved = service.publish(3L, null, null, "带附件", "正文", 2L,
                Announcement.ROLE_TEACHER, null, false, List.of(first, second));

        assertThat(saved.getStatus()).isEqualTo(Announcement.STATUS_PUBLISHED);
        ArgumentCaptor<AnnouncementAttachment> captor = ArgumentCaptor.forClass(AnnouncementAttachment.class);
        verify(attachmentMapper, org.mockito.Mockito.times(2)).insert(captor.capture());
        assertThat(captor.getAllValues()).extracting(AnnouncementAttachment::getSortOrder)
                .containsExactly(0, 1);
        assertThat(captor.getAllValues()).extracting(AnnouncementAttachment::getAnnouncementId)
                .containsOnly(100L);

        AnnouncementAttachment bad = new AnnouncementAttachment();
        bad.setFileName("坏链");
        bad.setFileUrl("https://evil.example/x");
        assertThatThrownBy(() -> service.publish(3L, null, null, "标题", "正文", 2L,
                Announcement.ROLE_TEACHER, null, false, List.of(bad)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("关联作业：落 relatedType/relatedId，通知跳作业页签；跨课程作业拒绝")
    void publishWithRelatedTaskPointsNotificationToTaskTab() {
        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any()))
                .thenReturn(List.of(enrollment(1L)));
        Task task = new Task();
        task.setId(55L);
        task.setCourseId(3L);
        when(taskService.getById(55L)).thenReturn(task);

        Announcement saved = service.publish(3L, null, null, "作业提醒", "周五前提交", 2L,
                Announcement.ROLE_TEACHER, null, false, List.of(), "task", 55L);

        assertThat(saved.getRelatedType()).isEqualTo("TASK");
        assertThat(saved.getRelatedId()).isEqualTo(55L);
        verify(notificationService).batchSendNotifications(any(), eq("作业提醒"), anyString(),
                eq("ANNOUNCEMENT"), anyString(), anyString(), eq("/student/courses/3/tasks"),
                anyString(), eq("ANNOUNCEMENT:100"));

        Task otherCourse = new Task();
        otherCourse.setId(56L);
        otherCourse.setCourseId(9L);
        when(taskService.getById(56L)).thenReturn(otherCourse);
        assertThatThrownBy(() -> service.publish(3L, null, null, "t", "c", 2L,
                Announcement.ROLE_TEACHER, null, false, List.of(), "TASK", 56L))
                .isInstanceOfSatisfying(BusinessException.class, e ->
                        assertThat(e.getCode()).isEqualTo(ApiCode.BAD_REQUEST));
    }

    @Test
    @DisplayName("关联考试：非课程公告 / 空 ID / 未知类型均拒绝")
    void publishRejectsInvalidRelatedBusiness() {
        Task task = new Task();
        task.setId(55L);
        task.setCourseId(3L);
        when(taskService.getById(55L)).thenReturn(task);
        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any())).thenReturn(List.of());

        assertThatThrownBy(() -> service.publish(null, 8L, null, "t", "c", 2L,
                Announcement.ROLE_TEACHER, null, false, List.of(), "TASK", 55L))
                .isInstanceOfSatisfying(BusinessException.class, e ->
                        assertThat(e.getMessage()).contains("课程公告"));
        assertThatThrownBy(() -> service.publish(3L, null, null, "t", "c", 2L,
                Announcement.ROLE_TEACHER, null, false, List.of(), "TASK", null))
                .isInstanceOfSatisfying(BusinessException.class, e ->
                        assertThat(e.getMessage()).contains("同时"));
        assertThatThrownBy(() -> service.publish(3L, null, null, "t", "c", 2L,
                Announcement.ROLE_TEACHER, null, false, List.of(), "USER", 1L))
                .isInstanceOfSatisfying(BusinessException.class, e ->
                        assertThat(e.getMessage()).contains("仅支持"));
    }

    @Test
    @DisplayName("提醒未读：只发未读受众、排除发布人、同日幂等不再发")
    void remindUnreadOnlyTargetsUnreadOncePerDay() {
        Announcement announcement = new Announcement();
        announcement.setId(300L);
        announcement.setCourseId(3L);
        announcement.setPublisherId(2L);
        announcement.setTitle("期中安排");
        announcement.setStatus(Announcement.STATUS_PUBLISHED);
        rows.put(300L, announcement);

        when(enrollmentService.list(ArgumentMatchers.<Wrapper<CourseEnrollment>>any()))
                .thenReturn(List.of(enrollment(1L), enrollment(2L)));
        Course course = new Course();
        course.setId(3L);
        course.setTeacherId(3L);
        when(courseService.getById(3L)).thenReturn(course);
        com.aicourse.communication.model.AnnouncementRead read = new com.aicourse.communication.model.AnnouncementRead();
        read.setAnnouncementId(300L);
        read.setUserId(1L);
        when(readMapper.selectList(any())).thenReturn(List.of(read));
        when(notificationService.count(any())).thenReturn(0L, 1L);

        com.aicourse.communication.model.NoticeVOs.AnnouncementRemindResultVO result = service.remindUnread(300L);

        assertThat(result.getUnreadCount()).isEqualTo(1);
        assertThat(result.getNotifiedCount()).isEqualTo(1);
        assertThat(result.getAlreadyReminded()).isFalse();
        assertThat(result.getDedupeKey()).startsWith("ANNOUNCEMENT_REMIND:300:");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Long>> idsCaptor = ArgumentCaptor.forClass(List.class);
        verify(notificationService).batchSendNotifications(idsCaptor.capture(), eq("公告提醒：期中安排"),
                anyString(), eq("ANNOUNCEMENT"), eq("ANNOUNCEMENT_REMIND"), anyString(), anyString(),
                anyString(), eq(result.getDedupeKey()));
        // 1 已读、2 是发布人 → 只剩 3（课程教师）
        assertThat(idsCaptor.getValue()).containsExactly(3L);

        when(notificationService.count(any())).thenReturn(1L);
        com.aicourse.communication.model.NoticeVOs.AnnouncementRemindResultVO again = service.remindUnread(300L);
        assertThat(again.getAlreadyReminded()).isTrue();
        assertThat(again.getNotifiedCount()).isZero();
    }

    @Test
    @DisplayName("提醒未读：公告不存在 404、撤回公告 400")
    void remindUnreadRejectsMissingAndWithdrawn() {
        assertThatThrownBy(() -> service.remindUnread(404L))
                .isInstanceOfSatisfying(BusinessException.class, e ->
                        assertThat(e.getCode()).isEqualTo(ApiCode.NOT_FOUND));
        Announcement withdrawn = new Announcement();
        withdrawn.setId(301L);
        withdrawn.setStatus(Announcement.STATUS_WITHDRAWN);
        rows.put(301L, withdrawn);
        assertThatThrownBy(() -> service.remindUnread(301L))
                .isInstanceOfSatisfying(BusinessException.class, e ->
                        assertThat(e.getCode()).isEqualTo(ApiCode.BAD_REQUEST));
    }

    @Test
    @DisplayName("公告已读：首读幂等写一条，批量已读按用户过滤")
    void markReadIsIdempotentAndBatchReadable() {
        when(readMapper.selectCount(any())).thenReturn(0L, 1L);
        service.markRead(7L, 8L);
        service.markRead(7L, 8L);
        verify(readMapper, org.mockito.Mockito.times(1)).insert(any(com.aicourse.communication.model.AnnouncementRead.class));

        com.aicourse.communication.model.AnnouncementRead read = new com.aicourse.communication.model.AnnouncementRead();
        read.setAnnouncementId(7L);
        read.setUserId(8L);
        when(readMapper.selectList(any())).thenReturn(List.of(read));
        assertThat(service.readIds(8L, List.of(7L, 9L))).containsExactly(7L);
    }
}



