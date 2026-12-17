package com.aicourse.extension.application;

import com.aicourse.extension.support.FakeJdbc;
import com.aicourse.shared.security.CourseAccessControl;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class WorkbenchLookupServiceTest {
    private final FakeJdbc jdbc = new FakeJdbc();
    private final CourseAccessControl access = mock(CourseAccessControl.class);
    private final WorkbenchLookupService service = new WorkbenchLookupService(jdbc, access);

    private Authentication auth(String role, Long id) {
        return new UsernamePasswordAuthenticationToken(id, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private FakeJdbc rows() {
        return jdbc
                .onList("FROM teaching_classes WHERE course_id=?", List.of(Map.of("id", 1L, "name", "教学1")))
                .onList("FROM course_enrollments", List.of(Map.of("id", 2L, "name", "张三")))
                .onList("FROM course_chapters", List.of(Map.of("id", 3L, "title", "第1章")))
                .onList("FROM chapter_items", List.of(Map.of("id", 4L, "title", "测验")))
                .onList("FROM tasks", List.of(Map.of("id", 5L, "title", "作业")))
                .onList("FROM submissions", List.of(Map.of("id", 6L)))
                .onList("FROM exam_papers", List.of(Map.of("id", 7L, "title", "试卷")))
                .onList("FROM exam_sessions", List.of(Map.of("id", 8L)))
                .onList("FROM questions", List.of(Map.of("id", 9L)))
                .onList("FROM course_groups", List.of(Map.of("id", 10L, "name", "小组")))
                .onList("FROM discussion_topics", List.of(Map.of("id", 11L, "title", "话题")))
                .onList("FROM discussion_posts", List.of(Map.of("id", 12L)))
                .onList("FROM resources", List.of(Map.of("id", 13L)))
                .onList("FROM knowledge_points", List.of(Map.of("id", 14L, "name", "TCP")))
                .onList("FROM sign_ins", List.of(Map.of("id", 15L, "title", "签到1")))
                .onList("FROM votes", List.of(Map.of("id", 16L, "title", "投票1")))
                .onList("FROM classroom_rush_activities", List.of(Map.of("id", 17L, "title", "抢答1")))
                .onList("FROM classroom_quiz_activities", List.of(Map.of("id", 18L, "title", "测验1")))
                .onList("FROM course_join_applications", List.of(Map.of("id", 19L)))
                .onList("FROM course_operation_reports", List.of(Map.of("id", 20L)))
                .onList("FROM question_variants", List.of(Map.of("id", 21L)))
                .onList("FROM chapter_quiz_sessions", List.of(Map.of("id", 22L)))
                .onList("FROM learning_paths", List.of(Map.of("id", 23L)))
                .onList("FROM learning_path_nodes", List.of(Map.of("id", 24L)))
                .onList("FROM grade_appeals", List.of(Map.of("id", 25L)))
                .onList("FROM random_student_picks", List.of(Map.of("id", 26L)));
    }

    @Test
    void courseContextTeacherReturnsAllSources() {
        rows();
        Map<String, Object> out = service.courseContext(4178L, auth("TEACHER", 2L));
        assertEquals(4178L, out.get("courseId"));
        assertEquals(1, ((List<?>) out.get("teachingClasses")).size());
        assertEquals(4, ((List<?>) out.get("activities")).size());
        assertTrue(out.containsKey("quizAttempts"));
        List<Map<String, Object>> activities = (List<Map<String, Object>>) out.get("activities");
        assertEquals("signin", activities.get(0).get("type"));
        assertEquals("签到 · 签到1", activities.get(0).get("label"));
    }

    @Test
    void courseContextStudentScopesPersonalQueriesAndEmptyActivities() {
        rows();
        Map<String, Object> out = service.courseContext(4178L, auth("STUDENT", 4L));
        assertEquals(24, out.size());
        assertEquals(4, ((List<?>) out.get("activities")).size());
    }

    @Test
    void courseContextNullAuthAndEmptyActivities() {
        Map<String, Object> out = service.courseContext(1L, null);
        assertEquals(1L, out.get("courseId"));
        assertTrue(((List<?>) out.get("activities")).isEmpty());
    }

    @Test
    void adminContextReturnsFourLists() {
        jdbc.onList("FROM courses", List.of(Map.of("id", 1L)))
                .onList("FROM users", List.of(Map.of("id", 2L)))
                .onList("FROM course_definitions", List.of(Map.of("id", 3L)))
                .onList("FROM tenants", List.of(Map.of("id", 4L)));
        Map<String, Object> out = service.adminContext();
        assertEquals(4, out.size());
        assertEquals(1, ((List<?>) out.get("tenants")).size());
    }
}