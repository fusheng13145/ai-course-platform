package com.aicourse.learning.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.learning.domain.StudentLearningService;
import com.aicourse.learning.model.StudentTodosVO;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 学生端学习核心控制器
 * 基础路径：/api/student（与既有 StudentController 共享 /student 前缀，端点互补）
 * <p>
 * 提供对标超星学习通的学生核心能力：
 * - 学习空间/首页聚合驾驶舱
 * - 成绩总览
 * - 学情可视化
 *
 * <p><b>V47（2026-12-05）下线说明</b>：原先挂在这里的 6 个端点已随「完成态统一到
 * {@code chapter_item_progress}」一并下线，避免对外存在两套完成度口径：
 * <ul>
 *   <li>{@code GET /student/courses/{courseId}/learning-center}、
 *       {@code GET /student/courses/{courseId}/progress-summary}
 *       —— 与 {@code GET /student/courses/{courseId}/outline}（V46）职责完全重叠，
 *       由 outline 统一提供「章节树 + 每章任务点总数/已完成数 + 本人完成态 + completionPercent」；</li>
 *   <li>{@code POST /student/courses/{courseId}/tasks/{taskId}/complete}、
 *       {@code GET /student/courses/{courseId}/tasks/{taskId}/video-state}、
 *       {@code POST /student/courses/{courseId}/tasks/{taskId}/video-heartbeat}、
 *       {@code POST /student/courses/{courseId}/tasks/{taskId}/quiz-submit}
 *       —— 按旧 {@code task_completions} 计的完成态写入/读取链路，
 *       改由 {@code /student/courses/{courseId}/items/{itemId}/**}（章节任务点口径）承担。</li>
 * </ul>
 * </p>
 */
@RestController
@RequestMapping("/student")
@PreAuthorize("hasRole('STUDENT')")
@Tag(name = "学生学习")
public class StudentLearningController {

    private static final Logger log = LoggerFactory.getLogger(StudentLearningController.class);

    private final StudentLearningService studentLearningService;

    public StudentLearningController(StudentLearningService studentLearningService) {
        this.studentLearningService = studentLearningService;
    }

    /** 学生首页/学习空间聚合驾驶舱 */
    @GetMapping("/dashboard")
    public ApiResponse<Map<String, Object>> dashboard(Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(studentLearningService.getStudentDashboard(userId));
    }

    /** 学生待办统一聚合（L1-08：未交作业 / 未完成任务点 / 待考 / 待签到，实时派生） */
    @GetMapping("/todos")
    public ApiResponse<StudentTodosVO> todos(Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(studentLearningService.getTodos(userId));
    }

    /** 学生成绩总览（按课程聚合作业/考试/总评） */
    @GetMapping("/grades")
    public ApiResponse<Map<String, Object>> grades(Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(studentLearningService.getGrades(userId));
    }

    /** 学生端学情可视化数据（D7：学习时长趋势 / 课程薄弱度雷达 / 学习活跃热力图） */
    @GetMapping("/analytics/visualization")
    public ApiResponse<Map<String, Object>> visualization(Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(studentLearningService.getVisualizationData(userId));
    }
}
