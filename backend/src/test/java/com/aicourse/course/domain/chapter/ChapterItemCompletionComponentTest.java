package com.aicourse.course.domain.chapter;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.ChapterItemProgress;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.course.infrastructure.ChapterItemProgressMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.course.model.ChapterItemCompletionDetailVO;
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

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 任务点完成明细（L1-01）：名单只含在读学生，缺失进度按未开始且有效秒 0，
 * 状态筛选只影响名单行，汇总始终是全班口径。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChapterItemCompletionComponentTest {

    @Mock
    private ChapterItemMapper itemMapper;
    @Mock
    private ChapterItemProgressMapper progressMapper;
    @Mock
    private CourseEnrollmentService enrollmentService;
    @Mock
    private UserService userService;
    @Mock
    private CourseAccessControl courseAccessControl;

    private ChapterItemCompletionComponent component;
    private ChapterItem item;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                ChapterItemProgress.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                CourseEnrollment.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                ChapterItem.class);
        component = new ChapterItemCompletionComponent(itemMapper, progressMapper, enrollmentService,
                userService, courseAccessControl);
        item = new ChapterItem();
        item.setId(501L);
        item.setCourseId(4178L);
        item.setChapterId(7003001L);
        item.setItemType("VIDEO");
        item.setTitle("1.1 视频");
        when(itemMapper.selectById(501L)).thenReturn(item);
    }

    private CourseEnrollment enrollment(Long studentId, boolean active, String approval) {
        CourseEnrollment enrollment = new CourseEnrollment();
        enrollment.setStudentId(studentId);
        enrollment.setIsActive(active);
        enrollment.setApprovalStatus(approval);
        return enrollment;
    }

    private User student(Long id, String studentId, String name) {
        User user = new User();
        user.setId(id);
        user.setStudentId(studentId);
        user.setUsername("u" + id);
        user.setFullName(name);
        return user;
    }

    private void roster(CourseEnrollment... enrollments) {
        List<User> all = List.of(student(1L, "2422107001", "张三"),
                student(2L, "2422107002", "李四"),
                student(3L, "2422107003", "王五"),
                student(4L, "2422107004", "赵六"));
        when(enrollmentService.list(org.mockito.ArgumentMatchers
                .<com.baomidou.mybatisplus.core.conditions.Wrapper<CourseEnrollment>>any()))
                .thenReturn(List.of(enrollments));
        when(userService.listByIds(any())).thenAnswer(invocation -> {
            java.util.Collection<Long> ids = invocation.getArgument(0);
            return all.stream().filter(user -> ids.contains(user.getId())).toList();
        });
    }

    @Test
    @DisplayName("名单=在读：查询按 is_active + APPROVED 收口，无进度的人未开始且有效秒 0、时间为空")
    void detail_rosterOnlyApprovedActive() {
        roster(enrollment(1L, true, "APPROVED"), enrollment(2L, true, "APPROVED"));
        ChapterItemProgress done = new ChapterItemProgress();
        done.setStudentId(1L);
        done.setCompleted(true);
        done.setWatchedSeconds(620);
        done.setUpdatedAt(LocalDateTime.of(2026, 12, 10, 9, 30));
        done.setCompletedAt(LocalDateTime.of(2026, 12, 10, 9, 30));
        when(progressMapper.selectList(any())).thenReturn(List.of(done));

        ChapterItemCompletionDetailVO detail = component.detail(501L, null, null);

        assertEquals(2, detail.studentCount());
        assertEquals(1, detail.completedCount());
        assertEquals(0, detail.inProgressCount());
        assertEquals(2, detail.rows().size());
        assertEquals("2422107001", detail.rows().get(0).studentNo());
        assertEquals("COMPLETED", detail.rows().get(0).status());
        assertEquals(620, detail.rows().get(0).effectiveSeconds());
        assertEquals("2422107002", detail.rows().get(1).studentNo());
        assertEquals("NOT_STARTED", detail.rows().get(1).status());
        assertEquals(0, detail.rows().get(1).effectiveSeconds());
        assertNull(detail.rows().get(1).lastActiveAt());
        assertNull(detail.rows().get(1).completedAt());
        verify(courseAccessControl).assertCanManageCourse(org.mockito.ArgumentMatchers.eq(4178L), any());

        // 名单口径钉在查询条件上：退课（is_active=false）与待审批（PENDING）不得进名单
        org.mockito.ArgumentCaptor<com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<CourseEnrollment>>
                captor = org.mockito.ArgumentCaptor.forClass(
                        com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper.class);
        verify(enrollmentService).list(captor.capture());
        String sql = captor.getValue().getSqlSegment();
        assertTrue(sql.contains("is_active"));
        assertTrue(sql.contains("approval_status"));
        assertTrue(captor.getValue().getParamNameValuePairs().containsValue(true));
        assertTrue(captor.getValue().getParamNameValuePairs().containsValue("APPROVED"));
    }

    @Test
    @DisplayName("状态筛选只筛名单行，汇总仍为全班口径")
    void detail_statusFilterKeepsTotals() {
        roster(enrollment(1L, true, "APPROVED"), enrollment(2L, true, "APPROVED"));
        ChapterItemProgress inProgress = new ChapterItemProgress();
        inProgress.setStudentId(2L);
        inProgress.setCompleted(false);
        inProgress.setWatchedSeconds(30);
        inProgress.setUpdatedAt(LocalDateTime.of(2026, 12, 10, 10, 0));
        when(progressMapper.selectList(any())).thenReturn(List.of(inProgress));

        ChapterItemCompletionDetailVO detail = component.detail(501L, "in_progress", null);

        assertEquals(2, detail.studentCount());
        assertEquals(0, detail.completedCount());
        assertEquals(1, detail.inProgressCount());
        assertEquals(1, detail.rows().size());
        assertEquals("IN_PROGRESS", detail.rows().get(0).status());
        assertEquals(30, detail.rows().get(0).effectiveSeconds());
    }

    @Test
    @DisplayName("图文任务点有效秒取停留秒数，状态为 ALL 与空等价")
    void detail_documentUsesDwellSeconds() {
        item.setItemType("DOCUMENT");
        roster(enrollment(1L, true, "APPROVED"));
        ChapterItemProgress done = new ChapterItemProgress();
        done.setStudentId(1L);
        done.setCompleted(true);
        done.setWatchedSeconds(999);
        done.setDwellSeconds(45);
        when(progressMapper.selectList(any())).thenReturn(List.of(done));

        ChapterItemCompletionDetailVO detail = component.detail(501L, "ALL", null);

        assertEquals(1, detail.rows().size());
        assertEquals(45, detail.rows().get(0).effectiveSeconds());
    }

    @Test
    @DisplayName("任务点不存在 404；课程缺失 400；未知状态 400")
    void detail_rejectsInvalidInput() {
        when(itemMapper.selectById(999L)).thenReturn(null);
        BusinessException missing = assertThrows(BusinessException.class,
                () -> component.detail(999L, null, null));
        assertEquals(ApiCode.NOT_FOUND, missing.getCode());

        item.setCourseId(null);
        BusinessException noCourse = assertThrows(BusinessException.class,
                () -> component.detail(501L, null, null));
        assertEquals(ApiCode.BAD_REQUEST, noCourse.getCode());

        item.setCourseId(4178L);
        roster(enrollment(1L, true, "APPROVED"));
        BusinessException badStatus = assertThrows(BusinessException.class,
                () -> component.detail(501L, "DONE", null));
        assertEquals(ApiCode.BAD_REQUEST, badStatus.getCode());
        assertTrue(badStatus.getMessage().contains("未知的完成状态"));
    }
}
