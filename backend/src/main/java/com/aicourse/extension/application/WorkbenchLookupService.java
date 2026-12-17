package com.aicourse.extension.application;

import com.aicourse.shared.security.AccessSupport;
import com.aicourse.shared.security.CourseAccessControl;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 扩展能力工作台的实体下拉数据源（非业务功能端点，仅服务于前端字段选择）。
 */
@Service
public class WorkbenchLookupService {
    private final JdbcTemplate jdbc;
    private final CourseAccessControl access;

    public WorkbenchLookupService(JdbcTemplate jdbc, CourseAccessControl access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    public Map<String, Object> courseContext(Long courseId, Authentication auth) {
        access.assertCanReadCourse(courseId, auth);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("courseId", courseId);
        out.put("teachingClasses", jdbc.queryForList(
                "SELECT id, name FROM teaching_classes WHERE course_id=? ORDER BY id", courseId));
        out.put("students", jdbc.queryForList(
                "SELECT u.id, u.full_name AS name, u.student_id AS studentNo FROM course_enrollments ce " +
                        "JOIN users u ON u.id=ce.student_id WHERE ce.course_id=? AND ce.is_active=1 " +
                        "AND ce.approval_status='APPROVED' ORDER BY u.id LIMIT 300", courseId));
        out.put("chapters", jdbc.queryForList(
                "SELECT id, title FROM course_chapters WHERE course_id=? ORDER BY order_index, id", courseId));
        out.put("chapterItems", jdbc.queryForList(
                "SELECT id, title, item_type FROM chapter_items WHERE course_id=? ORDER BY id LIMIT 300", courseId));
        out.put("tasks", jdbc.queryForList(
                "SELECT id, title FROM tasks WHERE course_id=? ORDER BY id LIMIT 300", courseId));
        out.put("submissions", jdbc.queryForList(
                "SELECT s.id, s.task_id, s.student_id, u.full_name AS student_name FROM submissions s " +
                        "JOIN tasks t ON t.id=s.task_id LEFT JOIN users u ON u.id=s.student_id " +
                        "WHERE t.course_id=? ORDER BY s.id DESC LIMIT 300", courseId));
        out.put("examPapers", jdbc.queryForList(
                "SELECT id, title FROM exam_papers WHERE course_id=? ORDER BY id LIMIT 200", courseId));
        out.put("examSessions", jdbc.queryForList(
                "SELECT s.id, s.exam_paper_id, s.student_id, s.status, u.full_name AS student_name " +
                        "FROM exam_sessions s JOIN exam_papers p ON p.id=s.exam_paper_id " +
                        "LEFT JOIN users u ON u.id=s.student_id WHERE p.course_id=? ORDER BY s.id DESC LIMIT 300",
                courseId));
        out.put("questions", jdbc.queryForList(
                "SELECT id, LEFT(content, 40) AS content, type FROM questions WHERE course_id=? AND is_active=1 " +
                        "ORDER BY id LIMIT 300", courseId));
        out.put("groups", jdbc.queryForList(
                "SELECT id, name FROM course_groups WHERE course_id=? ORDER BY id", courseId));
        out.put("topics", jdbc.queryForList(
                "SELECT id, title FROM discussion_topics WHERE course_id=? ORDER BY id DESC LIMIT 200", courseId));
        out.put("posts", jdbc.queryForList(
                "SELECT p.id, p.topic_id, p.author_id, LEFT(p.content, 40) AS content FROM discussion_posts p " +
                        "JOIN discussion_topics t ON t.id=p.topic_id WHERE t.course_id=? ORDER BY p.id DESC LIMIT 300",
                courseId));
        out.put("resources", jdbc.queryForList(
                "SELECT id, file_name FROM resources WHERE course_id=? ORDER BY id LIMIT 300", courseId));
        out.put("knowledgePoints", jdbc.queryForList(
                "SELECT id, name FROM knowledge_points WHERE course_id=? ORDER BY id LIMIT 500", courseId));
        List<Map<String, Object>> activities = new ArrayList<>();
        addActivities(activities, "signin", "签到",
                jdbc.queryForList("SELECT id, title FROM sign_ins WHERE course_id=? ORDER BY id DESC LIMIT 100", courseId));
        addActivities(activities, "vote", "投票",
                jdbc.queryForList("SELECT id, title FROM votes WHERE course_id=? ORDER BY id DESC LIMIT 100", courseId));
        addActivities(activities, "rush", "抢答",
                jdbc.queryForList("SELECT id, question AS title FROM classroom_rush_activities WHERE course_id=? ORDER BY id DESC LIMIT 100", courseId));
        addActivities(activities, "quiz", "课堂测验",
                jdbc.queryForList("SELECT id, title FROM classroom_quiz_activities WHERE course_id=? ORDER BY id DESC LIMIT 100", courseId));
        out.put("applications", jdbc.queryForList(
                "SELECT id, student_id, status, LEFT(reason, 30) AS reason FROM course_join_applications " +
                        "WHERE course_id=? ORDER BY id DESC LIMIT 200", courseId));
        out.put("reports", jdbc.queryForList(
                "SELECT id, period_type, period_start, period_end FROM course_operation_reports " +
                        "WHERE course_id=? ORDER BY id DESC LIMIT 100", courseId));
        out.put("activities", activities);
        boolean student = AccessSupport.hasRole(auth, "STUDENT");
        out.put("variants", jdbc.queryForList(
                "SELECT v.variant_question_id AS id, LEFT(q.content, 40) AS content, q.type " +
                        "FROM question_variants v JOIN questions q ON q.id=v.variant_question_id " +
                        "WHERE v.course_id=? ORDER BY v.id DESC LIMIT 200", courseId));
        out.put("quizAttempts", student
                ? jdbc.queryForList(
                        "SELECT s.id, s.item_id, s.student_id, u.full_name AS student_name, s.attempt_no, s.status, s.total_score, s.full_score " +
                                "FROM chapter_quiz_sessions s LEFT JOIN users u ON u.id=s.student_id " +
                                "WHERE s.course_id=? AND s.student_id=? ORDER BY s.id DESC LIMIT 200", courseId, auth.getPrincipal())
                : jdbc.queryForList(
                        "SELECT s.id, s.item_id, s.student_id, u.full_name AS student_name, s.attempt_no, s.status, s.total_score, s.full_score " +
                                "FROM chapter_quiz_sessions s LEFT JOIN users u ON u.id=s.student_id " +
                                "WHERE s.course_id=? ORDER BY s.id DESC LIMIT 200", courseId));
        out.put("paths", student
                ? jdbc.queryForList(
                        "SELECT id, path_name, status, completion_rate FROM learning_paths " +
                                "WHERE course_id=? AND student_id=? ORDER BY id DESC LIMIT 200", courseId, auth.getPrincipal())
                : jdbc.queryForList(
                        "SELECT p.id, p.path_name, p.status, p.completion_rate, p.student_id, u.full_name AS student_name " +
                                "FROM learning_paths p LEFT JOIN users u ON u.id=p.student_id " +
                                "WHERE p.course_id=? ORDER BY p.id DESC LIMIT 200", courseId));
        out.put("nodes", student
                ? jdbc.queryForList(
                        "SELECT n.id, n.learning_path_id, n.title, n.status FROM learning_path_nodes n " +
                                "JOIN learning_paths p ON p.id=n.learning_path_id " +
                                "WHERE p.course_id=? AND p.student_id=? ORDER BY n.learning_path_id DESC, n.order_index, n.id LIMIT 300",
                        courseId, auth.getPrincipal())
                : jdbc.queryForList(
                        "SELECT n.id, n.learning_path_id, n.title, n.status FROM learning_path_nodes n " +
                                "JOIN learning_paths p ON p.id=n.learning_path_id " +
                                "WHERE p.course_id=? ORDER BY n.learning_path_id DESC, n.order_index, n.id LIMIT 300", courseId));
        out.put("appeals", student
                ? jdbc.queryForList(
                        "SELECT id, student_id, component, reason, status FROM grade_appeals " +
                                "WHERE course_id=? AND student_id=? ORDER BY id DESC LIMIT 200", courseId, auth.getPrincipal())
                : jdbc.queryForList(
                        "SELECT a.id, a.student_id, u.full_name AS student_name, a.component, LEFT(a.reason, 30) AS reason, a.status " +
                                "FROM grade_appeals a LEFT JOIN users u ON u.id=a.student_id " +
                                "WHERE a.course_id=? ORDER BY a.id DESC LIMIT 200", courseId));
        out.put("picks", jdbc.queryForList(
                "SELECT r.id, r.student_id, u.full_name AS student_name, r.activity_id, r.round, r.score " +
                        "FROM random_student_picks r LEFT JOIN users u ON u.id=r.student_id " +
                        "WHERE r.course_id=? ORDER BY r.id DESC LIMIT 200", courseId));
        return out;
    }

    private void addActivities(List<Map<String, Object>> out, String type, String typeLabel, List<Map<String, Object>> rows) {
        for (Map<String, Object> row : rows) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", row.get("id"));
            item.put("type", type);
            item.put("label", typeLabel + " · " + String.valueOf(row.get("title")));
            out.add(item);
        }
    }

    public Map<String, Object> adminContext() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("courses", jdbc.queryForList(
                "SELECT c.id, c.name, c.teacher_id, u.full_name AS teacher_name FROM courses c " +
                        "LEFT JOIN users u ON u.id=c.teacher_id WHERE c.is_active=1 ORDER BY c.id"));
        out.put("teachers", jdbc.queryForList(
                "SELECT id, full_name AS name, username FROM users WHERE role='TEACHER' AND is_active=1 ORDER BY id LIMIT 300"));
        out.put("definitions", jdbc.queryForList(
                "SELECT id, code, name FROM course_definitions ORDER BY id LIMIT 300"));
        out.put("tenants", jdbc.queryForList("SELECT id, name FROM tenants ORDER BY id"));
        return out;
    }
}