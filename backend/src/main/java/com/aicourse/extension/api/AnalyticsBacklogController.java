package com.aicourse.extension.api;

import com.aicourse.extension.application.AnalyticsBacklogService;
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
@Tag(name = "分析报告与互动遗留收口")
public class AnalyticsBacklogController {
    private final AnalyticsBacklogService service;

    public AnalyticsBacklogController(AnalyticsBacklogService service) { this.service = service; }

    @GetMapping("/exam-papers/{id}/analysis")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> examAnalysis(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success(service.examAnalysis(id, auth));
    }

    @GetMapping("/exam-papers/{id}/analysis/xlsx")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ResponseEntity<byte[]> examAnalysisXlsx(@PathVariable Long id, Authentication auth) {
        Map<String, Object> f = service.examAnalysisXlsx(id, auth);
        return xlsx(String.valueOf(f.get("fileName")), (byte[]) f.get("bytes"));
    }

    @PostMapping("/analytics/course/{courseId}/reports")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> generateReport(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("运行报告已生成", service.generateCourseReport(courseId, body, auth));
    }

    @GetMapping("/analytics/course/{courseId}/reports")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<Map<String, Object>>> reports(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(service.listReports(courseId, auth));
    }

    @GetMapping("/analytics/reports/{id}/xlsx")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ResponseEntity<byte[]> reportXlsx(@PathVariable Long id, Authentication auth) {
        Map<String, Object> f = service.reportXlsx(id, auth);
        return xlsx(String.valueOf(f.get("fileName")), (byte[]) f.get("bytes"));
    }

    @GetMapping("/analytics/course/{courseId}/teaching-class/{teachingClassId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> classAnalytics(@PathVariable Long courseId, @PathVariable Long teachingClassId, Authentication auth) {
        return ApiResponse.success(service.classAnalytics(courseId, teachingClassId, auth));
    }

    @PutMapping("/analytics/course/{courseId}/thresholds")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> thresholds(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("阈值已保存", service.saveThresholds(courseId, body, auth));
    }

    @PostMapping("/discussions/posts/{id}/accept")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> accept(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success("已标记采纳", service.acceptPost(id, auth));
    }

    @GetMapping("/discussions/topics/{id}/wordcloud")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Map<String, Object>> wordCloud(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success(service.wordCloud(id, auth));
    }

    @GetMapping("/discussions/course/{courseId}/rules")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> getRules(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(service.getDiscussionRules(courseId, auth));
    }

    @PutMapping("/discussions/course/{courseId}/rules")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> saveRules(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("讨论规则已保存", service.saveDiscussionRules(courseId, body, auth));
    }

    @PostMapping("/discussions/course/{courseId}/rules/check")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Map<String, Object>> check(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success(service.checkDiscussionPost(courseId, body, auth));
    }

    @PutMapping("/interaction/rush/{id}/config")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> rushConfig(@PathVariable Long id, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("抢答规则已保存", service.configureRush(id, body, auth));
    }

    @PostMapping("/interaction/rush/{id}/join")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Map<String, Object>> rushJoin(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success(service.joinRush(id, auth));
    }

    @GetMapping("/interaction/rush/{id}/leaderboard")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<Map<String, Object>>> rushBoard(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success(service.rushLeaderboard(id, auth));
    }

    @PostMapping("/interaction/random-pick/course/{courseId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> randomPick(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success(service.randomPick(courseId, body, auth));
    }

    @PatchMapping("/interaction/random-pick/{pickId}/score")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> scorePick(@PathVariable Long pickId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("打分已记录", service.scorePick(pickId, body, auth));
    }

    @PutMapping("/tasks/{taskId}/group-mode")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> groupMode(@PathVariable Long taskId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("作业分组模式已保存", service.setTaskGroupMode(taskId, body, auth));
    }

    @PostMapping("/tasks/{taskId}/groups/{groupId}/grade")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> groupGrade(@PathVariable Long taskId, @PathVariable Long groupId,
                                                       @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("按组批阅已保存", service.gradeByGroup(taskId, groupId, body, auth));
    }

    @GetMapping("/resources/recommendations/course/{courseId}")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<List<Map<String, Object>>> recommendations(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(service.recommendResources(courseId, auth));
    }

    @PostMapping("/resources/recommendations/course/{courseId}/click")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Map<String, Object>> click(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success(service.clickRecommendation(courseId, body, auth));
    }

    @GetMapping("/questions/stats/course/{courseId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<Map<String, Object>>> questionStats(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(service.questionStats(courseId, auth));
    }

    private ResponseEntity<byte[]> xlsx(String fileName, byte[] bytes) {
        String encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .body(bytes);
    }
}