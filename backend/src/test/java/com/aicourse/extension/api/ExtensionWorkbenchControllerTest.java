package com.aicourse.extension.api;

import com.aicourse.extension.application.WorkbenchLookupService;
import com.aicourse.shared.web.ApiResponse;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.*;

class ExtensionWorkbenchControllerTest {
    @Test
    void courseContextDelegatesToService() {
        WorkbenchLookupService service = mock(WorkbenchLookupService.class);
        Authentication auth = mock(Authentication.class);
        Map<String, Object> data = Map.of("courseId", 1L);
        when(service.courseContext(1L, auth)).thenReturn(data);
        ExtensionWorkbenchController controller = new ExtensionWorkbenchController(service);

        ApiResponse<Map<String, Object>> resp = controller.courseContext(1L, auth);

        assertEquals(200, resp.getCode());
        assertSame(data, resp.getData());
        verify(service).courseContext(1L, auth);
    }

    @Test
    void adminContextDelegatesToService() {
        WorkbenchLookupService service = mock(WorkbenchLookupService.class);
        Map<String, Object> data = Map.of("courses", java.util.List.of());
        when(service.adminContext()).thenReturn(data);
        ExtensionWorkbenchController controller = new ExtensionWorkbenchController(service);

        ApiResponse<Map<String, Object>> resp = controller.adminContext();

        assertEquals(200, resp.getCode());
        assertSame(data, resp.getData());
        verify(service).adminContext();
    }
}