package com.aicourse.extension.api;

import com.aicourse.extension.application.LearningBacklogService;
import com.aicourse.shared.web.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "学习与课堂遗留收口")
public class LearningBacklogController {
    private final LearningBacklogService service;

    public LearningBacklogController(LearningBacklogService service) { this.service = service; }

    @PostMapping("/chapter-items/{itemId}/quiz-sessions/start")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Map<String, Object>> start(@PathVariable Long itemId, Authentication auth) {
        return ApiResponse.success(service.startQuiz(itemId, auth));
    }

    @GetMapping("/chapter-quiz-sessions/{sessionId}")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Map<String, Object>> session(@PathVariable Long sessionId, Authentication auth) {
        return ApiResponse.success(service.getQuizSession(sessionId, auth));
    }

    @PostMapping("/chapter-quiz-sessions/{sessionId}/submit")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Map<String, Object>> submit(@PathVariable Long sessionId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("测验已提交", service.submitQuizSession(sessionId, body, auth));
    }

    @GetMapping("/chapter-items/{itemId}/quiz-stats")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> stats(@PathVariable Long itemId, Authentication auth) {
        return ApiResponse.success(service.quizStats(itemId, auth));
    }

    @PutMapping("/chapters/{chapterId}/unlock-rule")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> rule(@PathVariable Long chapterId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("章节门禁已保存", service.setUnlockRule(chapterId, body, auth));
    }

    @GetMapping("/chapters/course/{courseId}/access")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Map<String, Object>> access(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(service.chapterAccess(courseId, auth));
    }

    @PostMapping("/chapters/{chapterId}/exemptions")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> exempt(@PathVariable Long chapterId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("豁免已登记", service.exemptChapter(chapterId, body, auth));
    }

    @PatchMapping("/interaction/{type}/{id}/class")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Map<String, Object>> activityClass(@PathVariable String type, @PathVariable Long id,
                                                          @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("活动范围已更新", service.updateActivityClass(type, id, body, auth));
    }

    @GetMapping("/interaction/course/{courseId}/stats/by-class")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Map<String, Object>> activityStats(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(service.activityStatsByClass(courseId, auth));
    }

    @PostMapping("/learning-paths/course/{courseId}/generate")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Map<String, Object>> generate(@PathVariable Long courseId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("学习路径已生成", service.generatePath(courseId, body, auth));
    }

    @GetMapping("/learning-paths/course/{courseId}/my")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<List<Map<String, Object>>> my(@PathVariable Long courseId, Authentication auth) {
        return ApiResponse.success(service.myPaths(courseId, auth));
    }

    @GetMapping("/learning-paths/{pathId}")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Map<String, Object>> detail(@PathVariable Long pathId) {
        return ApiResponse.success(service.pathDetail(pathId));
    }

    @PatchMapping("/learning-path-nodes/{nodeId}/target")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Map<String, Object>> bind(@PathVariable Long nodeId, @RequestBody Map<String, Object> body, Authentication auth) {
        return ApiResponse.success("目标已绑定", service.bindNodeTarget(nodeId, body, auth));
    }

    @PostMapping("/learning-path-nodes/{nodeId}/complete")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<Map<String, Object>> complete(@PathVariable Long nodeId, Authentication auth) {
        return ApiResponse.success("节点已完成", service.completeNode(nodeId, auth));
    }
}