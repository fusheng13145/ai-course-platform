package com.aicourse.enrollment.domain;

import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.enrollment.model.TeachingClass;
import com.aicourse.enrollment.model.TeachingClassInviteLog;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.enrollment.infrastructure.TeachingClassInviteLogMapper;
import com.aicourse.enrollment.infrastructure.TeachingClassMapper;
import com.aicourse.shared.security.TeachingClassAccessControl;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.enrollment.model.TeachingClassInviteVO;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TeachingClassInviteServiceImplTest {

    @Mock
    private TeachingClassMapper teachingClassMapper;
    @Mock
    private TeachingClassInviteLogMapper inviteLogMapper;
    @Mock
    private TeachingClassAccessControl accessControl;
    @Mock
    private CourseEnrollmentService enrollmentService;

    private TeachingClassInviteServiceImpl service;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), TeachingClass.class);
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), TeachingClassInviteLog.class);
        service = new TeachingClassInviteServiceImpl(
                teachingClassMapper, inviteLogMapper, accessControl, enrollmentService);
    }

    private TeachingClass activeClass() {
        TeachingClass tc = new TeachingClass();
        tc.setId(100L);
        tc.setCourseId(10L);
        tc.setName("计网 1 班");
        tc.setStatus("ACTIVE");
        return tc;
    }

    @Test
    @DisplayName("generate 生成 10 位码并写 GENERATE 留痕")
    void generate_writesCodeAndLog() {
        TeachingClass tc = activeClass();
        when(accessControl.assertRosterManage(100L, 9L)).thenReturn(tc);
        when(teachingClassMapper.selectCount(any())).thenReturn(0L);
        when(teachingClassMapper.updateById(any(TeachingClass.class))).thenReturn(1);

        TeachingClassInviteVO vo = service.generate(100L, 9L, 7);

        assertNotNull(vo.getInviteCode());
        assertEquals(10, vo.getInviteCode().length());
        assertTrue(vo.getExpiresAt().isAfter(LocalDateTime.now().plusDays(6)));
        ArgumentCaptor<TeachingClassInviteLog> log = ArgumentCaptor.forClass(TeachingClassInviteLog.class);
        verify(inviteLogMapper).insert(log.capture());
        assertEquals("GENERATE", log.getValue().getAction());
    }

    @Test
    @DisplayName("generate 非启用教学班拒绝")
    void generate_inactiveClassRejected() {
        TeachingClass tc = activeClass();
        tc.setStatus("DRAFT");
        when(accessControl.assertRosterManage(100L, 9L)).thenReturn(tc);

        assertThrows(BusinessException.class, () -> service.generate(100L, 9L, 7));
    }

    @Test
    @DisplayName("revoke 用显式 UPDATE 清空码与有效期（updateById 会忽略 null）")
    void revoke_clearsCodeAndExpiryExplicitly() {
        TeachingClass tc = activeClass();
        tc.setInviteCode("ABCDEFGHIJ");
        tc.setInviteExpiresAt(LocalDateTime.now().plusDays(1));
        when(accessControl.assertRosterManage(100L, 9L)).thenReturn(tc);
        when(teachingClassMapper.update(isNull(), any(Wrapper.class))).thenReturn(1);

        service.revoke(100L, 9L);

        verify(teachingClassMapper).update(isNull(), any(Wrapper.class));
        verify(teachingClassMapper, never()).updateById(any(TeachingClass.class));
        ArgumentCaptor<TeachingClassInviteLog> log = ArgumentCaptor.forClass(TeachingClassInviteLog.class);
        verify(inviteLogMapper).insert(log.capture());
        assertEquals("REVOKE", log.getValue().getAction());
    }

    @Test
    @DisplayName("joinByCode 不存在/过期统一拒绝")
    void joinByCode_invalidRejected() {
        when(teachingClassMapper.selectOne(any(Wrapper.class))).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.joinByCode(1L, "ABCDEFGHIJ", "127.0.0.1"));
    }

    @Test
    @DisplayName("joinByCode 成功仍走 enrollStudent 并写 JOIN 留痕")
    void joinByCode_callsEnrollmentAndLogs() {
        TeachingClass tc = activeClass();
        tc.setInviteCode("ABCDEFGHIJ");
        tc.setInviteEnabled(true);
        tc.setInviteExpiresAt(LocalDateTime.now().plusDays(1));
        CourseEnrollment enrollment = new CourseEnrollment();
        enrollment.setId(7L);
        when(teachingClassMapper.selectOne(any(Wrapper.class))).thenReturn(tc);
        when(enrollmentService.enrollStudent(1L, 10L, 100L)).thenReturn(enrollment);

        CourseEnrollment result = service.joinByCode(1L, "abcdefghij", "127.0.0.1");

        assertEquals(7L, result.getId());
        verify(enrollmentService).enrollStudent(1L, 10L, 100L);
        ArgumentCaptor<TeachingClassInviteLog> log = ArgumentCaptor.forClass(TeachingClassInviteLog.class);
        verify(inviteLogMapper).insert(log.capture());
        assertEquals("JOIN", log.getValue().getAction());
        assertEquals("ABCDEFGHIJ", log.getValue().getInviteCode());
    }
}
