package com.aicourse.learning.api;

import com.aicourse.learning.application.DiagnosisApplicationService;
import com.aicourse.learning.model.DiagnosisResultVO;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DiagnosisControllerTest {

    @Mock
    private DiagnosisApplicationService service;

    private Authentication auth(Long userId, String role) {
        return new UsernamePasswordAuthenticationToken(
                userId, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    @Test
    void studentCannotReadAnotherStudentDiagnosis() {
        DiagnosisController controller = new DiagnosisController(service);
        BusinessException ex = assertThrows(BusinessException.class,
                () -> controller.diagnose(4178L, 200L, auth(100L, "STUDENT")));
        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
    }

    @Test
    void studentReadsOwnAndTeacherCanReadOther() {
        DiagnosisController controller = new DiagnosisController(service);
        DiagnosisResultVO own = new DiagnosisResultVO();
        Authentication studentAuth = auth(100L, "STUDENT");
        when(service.diagnose(100L, 4178L, studentAuth)).thenReturn(own);
        assertSame(own, controller.diagnose(4178L, null, studentAuth).getData());

        DiagnosisResultVO other = new DiagnosisResultVO();
        Authentication teacherAuth = auth(900L, "TEACHER");
        when(service.diagnose(200L, 4178L, teacherAuth)).thenReturn(other);
        assertSame(other, controller.diagnose(4178L, 200L, teacherAuth).getData());
        verify(service).diagnose(200L, 4178L, teacherAuth);
    }
}