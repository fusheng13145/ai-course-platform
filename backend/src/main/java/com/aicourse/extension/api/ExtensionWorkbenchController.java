package com.aicourse.extension.api;

import com.aicourse.extension.application.WorkbenchLookupService;
import com.aicourse.shared.web.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@Tag(name = "扩展能力工作台数据源")
public class ExtensionWorkbenchController {
    private final WorkbenchLookupService service;

    public ExtensionWorkbenchController(WorkbenchLookupService service) {
        this.service = service;
    }

    @GetMapping("/extension/workbench/course/{courseId}")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Map<String, Object>> courseContext(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(service.courseContext(courseId, auth));
    }

    @GetMapping("/extension/workbench/admin")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Map<String, Object>> adminContext() {
        return ApiResponse.success(service.adminContext());
    }
}