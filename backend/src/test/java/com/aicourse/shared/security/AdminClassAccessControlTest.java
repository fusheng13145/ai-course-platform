package com.aicourse.shared.security;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.identity.model.AdminClass;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.identity.infrastructure.AdminClassMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AdminClassAccessControlTest {

    @Mock
    private AdminClassMapper adminClassMapper;

    @InjectMocks
    private AdminClassAccessControl accessControl;

    private AdminClass adminClass(Long advisorId) {
        AdminClass c = new AdminClass();
        c.setId(1L);
        c.setAdvisorTeacherId(advisorId);
        return c;
    }

    @Test
    @DisplayName("班级不存在时 404")
    void assertAdvisor_missingClass() {
        when(adminClassMapper.selectById(1L)).thenReturn(null);
        BusinessException e = assertThrows(BusinessException.class,
                () -> accessControl.assertAdminClassAdvisor(1L, 2L));
        assertEquals(ApiCode.NOT_FOUND, e.getCode());
        assertEquals("行政班不存在", e.getMessage());
    }

    @Test
    @DisplayName("操作者为空或非本班班主任时 403")
    void assertAdvisor_rejectsNullAndOtherTeacher() {
        when(adminClassMapper.selectById(1L)).thenReturn(adminClass(3L));

        BusinessException nullOperator = assertThrows(BusinessException.class,
                () -> accessControl.assertAdminClassAdvisor(1L, null));
        assertEquals(ApiCode.FORBIDDEN, nullOperator.getCode());

        BusinessException other = assertThrows(BusinessException.class,
                () -> accessControl.assertAdminClassAdvisor(1L, 2L));
        assertEquals(ApiCode.FORBIDDEN, other.getCode());
    }

    @Test
    @DisplayName("本班班主任通过并返回班级行")
    void assertAdvisor_allowsOwner() {
        AdminClass row = adminClass(2L);
        when(adminClassMapper.selectById(1L)).thenReturn(row);
        assertSame(row, accessControl.assertAdminClassAdvisor(1L, 2L));
        verifyNoMoreInteractions(adminClassMapper);
    }

    @Test
    @DisplayName("仅取班级行：存在返回、缺失 404")
    void requireAdminClass_bothBranches() {
        AdminClass row = adminClass(2L);
        when(adminClassMapper.selectById(1L)).thenReturn(row);
        assertSame(row, accessControl.requireAdminClass(1L));

        when(adminClassMapper.selectById(2L)).thenReturn(null);
        BusinessException e = assertThrows(BusinessException.class,
                () -> accessControl.requireAdminClass(2L));
        assertEquals(ApiCode.NOT_FOUND, e.getCode());
    }
}
