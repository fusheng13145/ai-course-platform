package com.aicourse.extension.api;

import com.aicourse.extension.application.GradeBacklogService;
import com.aicourse.shared.web.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "成绩与考试遗留收口")
public class GradeBacklogController {
    private final GradeBacklogService service;

    public GradeBacklogController(GradeBacklogService service) { this.service = service; }

    @PostMapping("/grade/publish/course/{courseId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> publish(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        Integer days = body.get("freezeDays") == null ? null : ((Number) body.get("freezeDays")).intValue();
        return ApiResponse.success("成绩已公示", service.publishGrades(courseId, days, auth));
    }

    @PostMapping("/grade/freeze/course/{courseId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> freeze(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        boolean freeze = body.get("freeze") == null || Boolean.parseBoolean(String.valueOf(body.get("freeze")));
        return ApiResponse.success(service.changeFreeze(courseId, freeze, auth));
    }

    @GetMapping("/grade/snapshots/course/{courseId}/student/{studentId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<Map<String, Object>>> snapshots(@PathVariable Long courseId, @PathVariable Long studentId, Authentication auth) {
        return ApiResponse.success(service.snapshots(courseId, studentId, auth));
    }

    @GetMapping("/grade/final/me/{courseId}/snapshot")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Map<String, Object>> mySnapshot(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(service.mySnapshot(courseId, auth));
    }

    @GetMapping("/grade/report/course/{courseId}/xlsx")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ResponseEntity<byte[]> xlsx(@PathVariable Long courseId, @RequestParam(required = false) Long teachingClassId, Authentication auth) {
        Map<String, Object> f = service.exportXlsx(courseId, teachingClassId, auth);
        String encoded = URLEncoder.encode(String.valueOf(f.get("fileName")), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body((byte[]) f.get("bytes"));
    }

    @PostMapping("/grade/appeals/course/{courseId}")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Map<String, Object>> appeal(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("申诉已提交", service.createAppeal(courseId, body, auth));
    }

    @GetMapping("/grade/appeals/course/{courseId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<Map<String, Object>>> appeals(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(service.listAppeals(courseId, auth));
    }

    @PatchMapping("/grade/appeals/{id}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> handleAppeal(@PathVariable Long id, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("申诉已处理", service.handleAppeal(id, body, auth));
    }

    @GetMapping("/grade/report/course/{courseId}/class/{teachingClassId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> classReport(@PathVariable Long courseId, @PathVariable Long teachingClassId, Authentication auth) {
        return ApiResponse.success(service.classReport(courseId, teachingClassId, auth));
    }

    @GetMapping("/exam-sessions/{sessionId}/attendance")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<Map<String, Object>>> attendance(@PathVariable Long sessionId, Authentication auth) {
        return ApiResponse.success(service.attendance(sessionId, auth));
    }

    @PatchMapping("/exam-sessions/{sessionId}/attendance")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> markAttendance(@PathVariable Long sessionId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("考勤已更新", service.markAttendance(sessionId, body, auth));
    }

    @PostMapping("/exam-sessions/{sessionId}/makeup")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> makeup(@PathVariable Long sessionId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("补考会话已创建", service.createMakeup(sessionId, body, auth));
    }

    @GetMapping("/exam-papers/{paperId}/aggregate/student/{studentId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> aggregate(@PathVariable Long paperId, @PathVariable Long studentId, Authentication auth) {
        return ApiResponse.success(service.aggregate(paperId, studentId, auth));
    }
}