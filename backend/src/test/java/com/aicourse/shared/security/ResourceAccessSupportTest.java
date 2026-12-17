package com.aicourse.shared.security;

import com.aicourse.storage.model.Resource;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ResourceAccessSupportTest {

    @Mock
    private CourseService courseService;
    @Mock
    private CourseEnrollmentService courseEnrollmentService;
    @Mock
    private AdminScopeGuard adminScopeGuard;
    @Mock
    private CourseAccessControl courseAccessControl;

    private ResourceAccessSupport support;

    @BeforeEach
    void setUp() {
        support = new ResourceAccessSupport(courseService, courseEnrollmentService, adminScopeGuard,
                courseAccessControl);
    }

    private Authentication studentAuth() {
        return new UsernamePasswordAuthenticationToken(7L, null,
                List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
    }

    @Test
    @DisplayName("studentTeachingClassId：非学生/空参数直接 null，学生返回选课教学班")
    void studentTeachingClassId_branches() {
        Authentication teacher = new UsernamePasswordAuthenticationToken(2L, null,
                List.of(new SimpleGrantedAuthority("ROLE_TEACHER")));
        assertNull(support.studentTeachingClassId(null, studentAuth()));
        assertNull(support.studentTeachingClassId(1L, teacher));
        assertNull(support.studentTeachingClassId(1L, null));
        when(courseEnrollmentService.studentTeachingClassId(7L, 1L)).thenReturn(5L);

        assertEquals(5L, support.studentTeachingClassId(1L, studentAuth()));
    }

    @Test
    @DisplayName("canAccessResource：班级级资源只对同班学生开放，未限定班级对全班开放")
    void canAccessResource_classScope() {
        Authentication auth = studentAuth();
        when(courseEnrollmentService.hasApprovedEnrollment(7L, 1L)).thenReturn(true);
        when(courseEnrollmentService.studentTeachingClassId(7L, 1L)).thenReturn(5L);

        Resource own = resource(5L);
        Resource other = resource(6L);
        Resource common = resource(null);

        assertTrue(support.canAccessResource(own, auth));
        assertFalse(support.canAccessResource(other, auth));
        assertTrue(support.canAccessResource(common, auth));
    }

    @Test
    @DisplayName("canAccessResource：无有效选课/无课程/非 Long principal 一律拒绝")
    void canAccessResource_rejectsWithoutEnrollment() {
        Authentication auth = studentAuth();
        Resource scoped = resource(5L);
        when(courseEnrollmentService.hasApprovedEnrollment(7L, 1L)).thenReturn(false);

        assertFalse(support.canAccessResource(scoped, auth));
        assertFalse(support.canAccessResource(resource(null), auth));
        assertFalse(support.canAccessResource(scoped, null));
        assertFalse(support.canAccessResource(scoped,
                new UsernamePasswordAuthenticationToken("anonymous", null, List.of())));
    }

    private Resource resource(Long teachingClassId) {
        Resource resource = new Resource();
        resource.setCourseId(1L);
        resource.setTeachingClassId(teachingClassId);
        return resource;
    }
}
