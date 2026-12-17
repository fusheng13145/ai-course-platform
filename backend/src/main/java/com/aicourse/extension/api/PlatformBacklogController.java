package com.aicourse.extension.api;

import com.aicourse.extension.application.PlatformBacklogService;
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
@Tag(name = "平台化遗留收口")
public class PlatformBacklogController {
    private final PlatformBacklogService service;

    public PlatformBacklogController(PlatformBacklogService service) { this.service = service; }

    @GetMapping("/courses/catalog")
    @PreAuthorize("permitAll()")
    public ApiResponse<List<Map<String, Object>>> catalog(@RequestParam(required = false) String keyword,
                                                          @RequestParam(required = false) String category,
                                                          @RequestParam(required = false) String difficulty) {
        return ApiResponse.success(service.catalog(keyword, category, difficulty));
    }

    @GetMapping("/courses/catalog/{definitionId}")
    @PreAuthorize("permitAll()")
    public ApiResponse<Map<String, Object>> catalogDetail(@PathVariable Long definitionId) {
        return ApiResponse.success(service.catalogDetail(definitionId));
    }

    @PostMapping("/courses/catalog/{courseId}/apply")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Map<String, Object>> apply(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("入课申请已提交", service.applyJoin(courseId, body, auth));
    }

    @GetMapping("/courses/catalog/applications/my")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<List<Map<String, Object>>> myApplications(Authentication auth) {
        return ApiResponse.success(service.myApplications(auth));
    }

    @GetMapping("/courses/{courseId}/join-applications")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<Map<String, Object>>> applications(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(service.courseApplications(courseId, auth));
    }

    @PatchMapping("/courses/join-applications/{id}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> review(@PathVariable Long id, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("申请已处理", service.reviewApplication(id, body, auth));
    }

    @PostMapping("/push/subscribe")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Map<String, Object>> subscribe(@RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("推送订阅已登记", service.subscribePush(body, auth));
    }

    @PostMapping("/push/unsubscribe")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Map<String, Object>> unsubscribe(@RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success(service.unsubscribePush(body, auth));
    }

    @GetMapping("/push/subscriptions")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<Map<String, Object>>> subscriptions(Authentication auth) {
        return ApiResponse.success(service.myPushSubscriptions(auth));
    }

    @GetMapping("/push/status")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Map<String, Object>> pushStatus(Authentication auth) {
        return ApiResponse.success(service.pushStatus(auth));
    }

    @PutMapping("/course-groups/{groupId}/config")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> groupConfig(@PathVariable Long groupId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("分组配置已保存", service.configureGroup(groupId, body, auth));
    }

    @PostMapping("/course-groups/{groupId}/join")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Map<String, Object>> groupJoin(@PathVariable Long groupId, Authentication auth) {
        return ApiResponse.success("已加入分组", service.selfJoinGroup(groupId, auth));
    }

    @PutMapping("/tasks/{taskId}/peer-review/weights")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> peerWeights(@PathVariable Long taskId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("互评权重已保存", service.savePeerWeights(taskId, body, auth));
    }

    @PostMapping("/tasks/{taskId}/groups/{groupId}/attachment")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Map<String, Object>> groupAttachment(@PathVariable Long taskId, @PathVariable Long groupId,
                                                            @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("分组附件提交已保存", service.submitGroupAttachment(taskId, groupId, body, auth));
    }

    @GetMapping("/interop/qti/export/{examPaperId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ResponseEntity<byte[]> qtiExport(@PathVariable Long examPaperId, Authentication auth) {
        Map<String, Object> f = service.exportQti(examPaperId, auth);
        String encoded = URLEncoder.encode(String.valueOf(f.get("fileName")), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.APPLICATION_XML).body((byte[]) f.get("xml"));
    }

    @PostMapping("/interop/qti/import/{courseId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> qtiImport(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("QTI 导入完成", service.importQti(courseId, String.valueOf(body.getOrDefault("xml", "")), auth));
    }

    @PostMapping("/interop/lti/deep-linking/{courseId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> ltiLinking(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(service.ltiDeepLinking(courseId, auth));
    }

    @PostMapping("/interop/lti/score-return/{courseId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> ltiScore(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("成绩回传已入队", service.ltiScoreReturn(courseId, body, auth));
    }

    @PostMapping("/interop/scorm/import/{courseId}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> scormImport(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("SCORM 导入已登记", service.scormImport(courseId, body, auth));
    }

    @PostMapping("/integration/sync/{courseId}/roster")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> syncRoster(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("名单同步完成", service.syncRoster(courseId, body, auth));
    }

    @PostMapping("/integration/sync/{courseId}/grades")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> syncGrades(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("成绩同步完成", service.syncGrades(courseId, body, auth));
    }

    @GetMapping("/integration/sync/{courseId}/jobs")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<List<Map<String, Object>>> syncJobs(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(service.syncJobs(courseId, auth));
    }

    @PostMapping("/admin/batch/course-teacher")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Map<String, Object>> batchTeacher(@RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("跨教师批次已处理", service.batchTransferTeachers(body, auth));
    }

    @PostMapping("/admin/batch/enrollments/auto-withdraw")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Map<String, Object>> autoWithdraw(@RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("名单自动退选已执行", service.autoWithdrawRoster(body, auth));
    }

    @PostMapping("/admin/batch/course-definitions/recycle")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Map<String, Object>> recycleDefinitions(@RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("课程定义回收已执行", service.recycleDefinitions(body, auth));
    }

    @GetMapping("/admin/tenants/{id}/quota")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Map<String, Object>> tenantQuota(@PathVariable Long id) {
        return ApiResponse.success(service.tenantQuota(id));
    }

    @PutMapping("/admin/tenants/{id}/quota")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Map<String, Object>> updateTenantQuota(@PathVariable Long id, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("租户配额已更新", service.updateTenantQuota(id, body, auth));
    }

    @GetMapping("/admin/dashboard/campus")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Map<String, Object>> campusDashboard(@RequestParam(defaultValue = "false") boolean refresh) {
        return ApiResponse.success(service.campusDashboard(refresh));
    }
}