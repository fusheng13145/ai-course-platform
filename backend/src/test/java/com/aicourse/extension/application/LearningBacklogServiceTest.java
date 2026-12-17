package com.aicourse.extension.application;

import com.aicourse.extension.support.FakeJdbc;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LearningBacklogServiceTest {
    private final FakeJdbc jdbc = new FakeJdbc();
    private final CourseAccessControl access = mock(CourseAccessControl.class);
    private final LearningBacklogService service = new LearningBacklogService(jdbc, access, new ObjectMapper());
    private final Authentication student = new UsernamePasswordAuthenticationToken(4L, null,
            List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));
    private final Authentication teacher = new UsernamePasswordAuthenticationToken(2L, null,
            List.of(new SimpleGrantedAuthority("ROLE_TEACHER")));

    private Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }

    @Test
    void startQuizCoversPublishValuesActiveSessionAndValidation() {
        assertThrows(BusinessException.class, () -> service.startQuiz(1L, student));
        jdbc.onList("FROM chapter_quiz_sessions WHERE item_id=? AND student_id=? AND status='IN_PROGRESS'",
                List.of(map("id", 7L, "student_id", 4L, "deadline_at", LocalDateTime.now().plusHours(1))));
        jdbc.onMap("SELECT * FROM chapter_quiz_sessions WHERE id=?", map("id", 7L, "student_id", 4L));
        for (Object published : new Object[]{null, 0, "0", false, "x"}) {
            jdbc.onList("FROM chapter_items WHERE id=?", List.of(map("id", 1L, "is_published", published)));
            assertThrows(BusinessException.class, () -> service.startQuiz(1L, student));
        }
        for (Object published : new Object[]{true, 1, "1", "true", "TRUE"}) {
            jdbc.onList("FROM chapter_items WHERE id=?", List.of(map("id", 1L, "course_id", 1L, "is_published", published)));
            Map<String, Object> out = service.startQuiz(1L, student);
            assertEquals(7L, out.get("id"));
            assertTrue(out.containsKey("remainingSeconds"));
        }
    }

    @Test
    void startQuizCoversQuestionIdsParsingTimeLimitAndIncludeQuestions() {
        jdbc.onList("FROM chapter_quiz_sessions WHERE item_id=? AND student_id=? AND status='IN_PROGRESS'", List.of());
        jdbc.onObject("SELECT COALESCE(MAX(attempt_no),0)+1", 1);
        jdbc.onMap("SELECT * FROM chapter_quiz_sessions WHERE id=?", map("id", 1000L, "student_id", 4L,
                "question_order", "[101,102]", "deadline_at", Timestamp.valueOf(LocalDateTime.now().plusHours(1))));
        jdbc.onList("SELECT id,type,content,options,score FROM questions WHERE id=?", List.of(map("id", 101L)));

        for (String ids : new String[]{null, "", "[]", "[", ","}) {
            Map<String, Object> item = map("id", 1L, "course_id", 1L, "is_published", 1, "question_ids", ids);
            jdbc.onList("FROM chapter_items WHERE id=?", List.of(item));
            assertThrows(BusinessException.class, () -> service.startQuiz(1L, student));
        }
        for (String ids : new String[]{"[101,null,102]", "101,102", "101"}) {
            Map<String, Object> item = map("id", 1L, "course_id", 1L, "is_published", 1, "question_ids", ids,
                    "time_limit", null);
            jdbc.onList("FROM chapter_items WHERE id=?", List.of(item));
            Map<String, Object> out = service.startQuiz(1L, student);
            assertFalse(((List<?>) out.get("questions")).isEmpty());
        }
        jdbc.onList("SELECT id,type,content,options,score FROM questions WHERE id=?", List.of());
        jdbc.onList("FROM chapter_items WHERE id=?", List.of(map("id", 2L, "course_id", 1L, "is_published", true,
                "question_ids", "101", "time_limit", 30)));
        Map<String, Object> timed = service.startQuiz(2L, student);
        assertEquals(0, ((List<?>) timed.get("questions")).size());
    }

    @Test
    void quizSessionGetAndSubmitCoverAllBranches() {
        jdbc.onMap("SELECT * FROM chapter_quiz_sessions WHERE id=?", map("id", 1L, "student_id", 5L));
        assertThrows(BusinessException.class, () -> service.getQuizSession(1L, student));

        for (Object deadline : new Object[]{null, LocalDateTime.now().plusHours(1),
                Timestamp.valueOf(LocalDateTime.now().plusHours(1)), new java.sql.Date(System.currentTimeMillis()),
                "2099-01-01T10:00:00", "2099-01-01 10:00:00"}) {
            jdbc.onMap("SELECT * FROM chapter_quiz_sessions WHERE id=?", map("id", 1L, "student_id", 4L,
                    "question_order", "[]", "deadline_at", deadline));
            assertNotNull(service.getQuizSession(1L, student).get("remainingSeconds"));
        }

        jdbc.onMap("SELECT * FROM chapter_quiz_sessions WHERE id=?", map("id", 1L, "student_id", 5L));
        assertThrows(BusinessException.class, () -> service.submitQuizSession(1L, Map.of(), student));
        jdbc.onMap("SELECT * FROM chapter_quiz_sessions WHERE id=?", map("id", 1L, "student_id", 4L, "status", "SUBMITTED"));
        assertEquals("SUBMITTED", service.submitQuizSession(1L, Map.of(), student).get("status"));
        jdbc.onMap("SELECT * FROM chapter_quiz_sessions WHERE id=?", map("id", 1L, "student_id", 4L,
                "status", "IN_PROGRESS", "deadline_at", Timestamp.valueOf(LocalDateTime.now().minusHours(1))));
        assertThrows(BusinessException.class, () -> service.submitQuizSession(1L, Map.of(), student));

        jdbc.onMap("SELECT * FROM chapter_quiz_sessions WHERE id=?", map("id", 1L, "student_id", 4L,
                "status", "IN_PROGRESS", "deadline_at", Timestamp.valueOf(LocalDateTime.now().plusHours(1)),
                "started_at", Timestamp.valueOf(LocalDateTime.now().minusMinutes(5)),
                "question_order", "[101,102,103]"));
        jdbc.onList("SELECT id,type,content,correct_answers,score,explanation FROM questions WHERE id=?", List.of());
        AtomicInteger qCall = new AtomicInteger();
        jdbc.onList("SELECT id,type,content,correct_answers,score,explanation FROM questions WHERE id=?", () -> switch (qCall.getAndIncrement()) {
            case 0 -> List.of(map("id", 101L, "correct_answers", "[\"A\"]", "score", null));
            case 1 -> List.of(map("id", 102L, "correct_answers", "B", "score", 5));
            default -> List.of();
        });
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("answers", map("101", "A", "102", "C"));
        Map<String, Object> submitted = service.submitQuizSession(1L, body, student);
        assertEquals(1L, submitted.get("id"));

        body.put("answers", "not-a-map");
        qCall.set(0);
        service.submitQuizSession(1L, body, student);
    }

    @Test
    void quizStatsCoversAverageResultsAndParsing() {
        assertThrows(BusinessException.class, () -> service.quizStats(1L, teacher));
        Map<String, Object> item = map("course_id", 1L, "chapter_id", 2L, "question_ids", "[101,102]");
        jdbc.onList("FROM chapter_items WHERE id=?", List.of(item));
        jdbc.onList("FROM chapter_quiz_sessions WHERE item_id=? AND status='SUBMITTED'", List.of());
        jdbc.onList("FROM course_enrollments ce LEFT JOIN users u", List.of(map("student_id", 4L)));
        Map<String, Object> empty = service.quizStats(1L, teacher);
        assertNull(empty.get("averageScore"));
        assertEquals(1, ((List<?>) empty.get("unsubmitted")).size());

        jdbc.onList("FROM chapter_quiz_sessions WHERE item_id=? AND status='SUBMITTED'", List.of(
                map("student_id", 4L, "total_score", 80, "result", "[{\"questionId\":101,\"correct\":true},{\"questionId\":999,\"correct\":true}]"),
                map("student_id", 5L, "total_score", null, "result", "bad-json"),
                map("student_id", 6L, "total_score", 60, "result", null)));
        Map<String, Object> out = service.quizStats(1L, teacher);
        assertEquals(3, out.get("submittedCount"));
        assertEquals(46.67, out.get("averageScore"));
        assertEquals(2, ((List<?>) out.get("questions")).size());
    }

    @Test
    void unlockRuleAndChapterAccessCoverModesAndThresholds() {
        assertThrows(BusinessException.class, () -> service.setUnlockRule(1L, Map.of("mode", "OPEN"), teacher));
        jdbc.onList("FROM course_chapters WHERE id=?", List.of(map("course_id", 1L)));
        jdbc.onMap("SELECT id,course_id,title,unlock_mode,unlock_threshold FROM course_chapters WHERE id=?", map("id", 1L));
        assertThrows(BusinessException.class, () -> service.setUnlockRule(1L, Map.of("mode", "BAD"), teacher));
        assertThrows(BusinessException.class, () -> service.setUnlockRule(1L, Map.of("mode", "MASTERY"), teacher));
        assertThrows(BusinessException.class, () -> service.setUnlockRule(1L, Map.of("mode", "MASTERY", "threshold", -1), teacher));
        assertThrows(BusinessException.class, () -> service.setUnlockRule(1L, Map.of("mode", "MASTERY", "threshold", 101), teacher));
        assertEquals(1L, service.setUnlockRule(1L, Map.of("mode", "MASTERY", "threshold", 60), teacher).get("id"));
        assertEquals(1L, service.setUnlockRule(1L, Map.of("mode", "open"), teacher).get("id"));

        List<Map<String, Object>> chapters = List.of(
                map("id", 1L, "title", "c1", "unlock_mode", null, "unlock_threshold", null),
                map("id", 2L, "title", "c2", "unlock_mode", "OPEN", "unlock_threshold", null),
                map("id", 3L, "title", "c3", "unlock_mode", "SEQUENTIAL", "unlock_threshold", null),
                map("id", 4L, "title", "c4", "unlock_mode", "MASTERY", "unlock_threshold", null),
                map("id", 5L, "title", "c5", "unlock_mode", "MASTERY", "unlock_threshold", 80));
        jdbc.onList("FROM course_chapters WHERE course_id=?", chapters);
        jdbc.onList("FROM chapter_unlock_exemptions", List.of(map("chapter_id", 1L)));
        jdbc.onMap("SELECT sequential_unlock FROM courses WHERE id=?", map("sequential_unlock", 0));
        jdbc.onObject("SELECT AVG(CASE status", 0.9);
        AtomicInteger doneCall = new AtomicInteger();
        jdbc.onObject("SELECT COUNT(*) FROM chapter_items ci", () -> doneCall.getAndIncrement() % 2 == 0 ? 1 : 0);
        Map<String, Object> accessOut = service.chapterAccess(1L, student);
        assertEquals(5, ((List<?>) accessOut.get("chapters")).size());
        assertEquals(90.0, accessOut.get("masteryAverage"));

        jdbc.onMap("SELECT sequential_unlock FROM courses WHERE id=?", map("sequential_unlock", "true"));
        jdbc.onObject("SELECT AVG(CASE status", (Object) null);
        doneCall.set(0);
        Map<String, Object> seq = service.chapterAccess(1L, student);
        assertNull(seq.get("masteryAverage"));
        assertEquals("SEQUENTIAL", ((List<Map<String, Object>>) seq.get("chapters")).get(0).get("mode"));
    }

    @Test
    void exemptAndActivityClassCoverAllTypesAndValidation() {
        assertThrows(BusinessException.class, () -> service.exemptChapter(1L, Map.of(), teacher));
        jdbc.onList("FROM course_chapters WHERE id=?", List.of(map("course_id", 1L)));
        Map<String, Object> ex = service.exemptChapter(1L, Map.of("studentId", 4L, "reason", "病假"), teacher);
        assertEquals(true, ex.get("exempt"));
        assertEquals(4L, ex.get("studentId"));

        assertThrows(BusinessException.class, () -> service.updateActivityClass("bad", 1L, Map.of(), teacher));
        jdbc.onList("FROM ", List.of());
        assertThrows(BusinessException.class, () -> service.updateActivityClass("signin", 1L, Map.of(), teacher));

        jdbc.onList("FROM sign_ins", List.of(map("course_id", 1L, "title", "签到")));
        jdbc.onList("FROM votes", List.of(map("course_id", 1L, "title", "投票")));
        jdbc.onList("FROM classroom_rush_activities", List.of(map("course_id", 1L, "question", "抢答")));
        jdbc.onList("FROM classroom_quiz_activities", List.of(map("course_id", 1L, "title", "测验")));
        jdbc.onObject("SELECT COUNT(*) FROM teaching_classes", 1);
        jdbc.onMap("SELECT * FROM", map("id", 1L));
        jdbc.onList("FROM course_enrollments WHERE course_id=?", List.of(map("student_id", 4L)));

        assertEquals(1L, service.updateActivityClass("signin", 1L, Map.of("teachingClassId", 5L), teacher).get("id"));
        assertEquals(1L, service.updateActivityClass("vote", 1L, Map.of("status", "CLOSED", "startedAt", "now"), teacher).get("id"));
        assertEquals(1L, service.updateActivityClass("rush", 1L, Map.of("status", "OPEN", "closedAt", "later"), teacher).get("id"));
        assertEquals(1L, service.updateActivityClass("quiz", 1L, Map.of("closedAt", "later"), teacher).get("id"));

        jdbc.onObject("SELECT COUNT(*) FROM teaching_classes", 0);
        assertThrows(BusinessException.class, () -> service.updateActivityClass("signin", 1L, Map.of("teachingClassId", 5L), teacher));
        jdbc.onObject("SELECT COUNT(*) FROM teaching_classes", 1);
        jdbc.onList("FROM course_enrollments WHERE course_id=?", List.of());
        assertNotNull(service.updateActivityClass("quiz", 1L, Map.of("status", "CLOSED"), teacher));
    }

    @Test
    void activityStatsCoversClassLoopAndNullCounts() {
        jdbc.onList("FROM teaching_classes WHERE course_id=?", List.of(map("id", 1L, "name", "班1"), map("id", 2L, "name", "班2")));
        jdbc.onObject("SELECT COUNT(*)", 5L);
        assertEquals(2, ((List<?>) service.activityStatsByClass(1L, teacher).get("classes")).size());
        jdbc.onObject("SELECT COUNT(*)", (Object) null);
        assertNotNull(service.activityStatsByClass(1L, teacher));
        jdbc.onList("FROM teaching_classes WHERE course_id=?", List.of());
        assertEquals(0, ((List<?>) service.activityStatsByClass(1L, teacher).get("classes")).size());
    }

    @Test
    void generatePathCoversValidationTopoCyclesPrereqAndNodes() {
        jdbc.onMap("SELECT * FROM learning_paths WHERE id=?", map("id", 1000L));
        jdbc.onList("FROM learning_path_nodes WHERE learning_path_id=?", List.of(map("id", 1L)));
        assertThrows(BusinessException.class, () -> service.generatePath(1L, Map.of("availableMinutesPerDay", 5), student));
        assertThrows(BusinessException.class, () -> service.generatePath(1L, Map.of("availableMinutesPerDay", 800), student));
        assertThrows(BusinessException.class, () -> service.generatePath(1L, Map.of(), student));

        List<Map<String, Object>> kps = new ArrayList<>();
        for (long i = 1; i <= 8; i++) kps.add(map("id", i, "name", "K" + i, "description", "d", "estimated_time", i == 1 ? null : 20));
        jdbc.onList("FROM knowledge_points WHERE course_id=?", kps);
        List<Map<String, Object>> edges = List.of(
                map("source_id", 1L, "target_id", 2L), map("source_id", 2L, "target_id", 3L),
                map("source_id", 1L, "target_id", 2L), map("source_id", 1L, "target_id", 1L),
                map("source_id", 99L, "target_id", 1L));
        jdbc.onList("FROM knowledge_point_relations kr", edges);
        Map<String, Object> out = service.generatePath(1L, map("availableMinutesPerDay", 90, "targetKnowledgePointId", 3L,
                "goal", "冲刺"), student);
        assertEquals(1000L, out.get("id"));

        jdbc.onList("FROM knowledge_point_relations kr", List.of(
                map("source_id", 1L, "target_id", 2L), map("source_id", 2L, "target_id", 1L)));
        assertNotNull(service.generatePath(1L, map("availableMinutesPerDay", null), student));
    }

    @Test
    void nodeBindCompleteAndPathsCoverBranches() {
        assertThrows(BusinessException.class, () -> service.bindNodeTarget(1L, Map.of(), student));
        jdbc.onList("FROM learning_path_nodes n JOIN learning_paths p", List.of(map("student_id", 5L)));
        assertThrows(BusinessException.class, () -> service.bindNodeTarget(1L, Map.of(), student));
        jdbc.onList("FROM learning_path_nodes n JOIN learning_paths p", List.of(map("student_id", 4L, "course_id", 1L)));
        jdbc.onMap("SELECT * FROM learning_path_nodes WHERE id=?", map("id", 1L));
        assertThrows(BusinessException.class, () -> service.bindNodeTarget(1L, Map.of("targetType", "BAD"), student));
        assertEquals(1L, service.bindNodeTarget(1L, Map.of("targetType", "task", "targetId", 9L), student).get("id"));

        assertThrows(BusinessException.class, () -> service.completeNode(1L, student));
        jdbc.onObject("SELECT COUNT(*) FROM learning_path_nodes", 0L);
        assertNotNull(service.pathDetail(1L));
        jdbc.onList("FROM learning_paths WHERE student_id=?", List.of(map("id", 1L)));
        assertEquals(1, service.myPaths(1L, student).size());

        jdbc.onList("FROM learning_path_nodes n JOIN learning_paths p", List.of(map("student_id", 5L)));
        assertThrows(BusinessException.class, () -> service.completeNode(1L, student));
        jdbc.onList("FROM learning_path_nodes n JOIN learning_paths p", List.of(map("student_id", 4L, "course_id", 1L,
                "target_id", null, "path_id", 9L)));
        assertThrows(BusinessException.class, () -> service.completeNode(1L, student));
        jdbc.onList("FROM learning_path_nodes n JOIN learning_paths p", List.of(map("student_id", 4L, "course_id", 1L,
                "target_id", 8L, "target_type", "TASK", "path_id", 9L)));
        jdbc.onMap("SELECT * FROM learning_path_nodes WHERE id=?", map("id", 1L));

        jdbc.onObject("FROM submissions", 0L);
        jdbc.onObject("FROM task_completions", 0L);
        assertThrows(BusinessException.class, () -> service.completeNode(1L, student));
        jdbc.onObject("FROM submissions", 1L);
        jdbc.onObject("SELECT COUNT(*) FROM learning_path_nodes WHERE learning_path_id=? AND status='COMPLETED'", 1L);
        jdbc.onObject("SELECT COUNT(*) FROM learning_path_nodes WHERE learning_path_id=?", 1L);
        assertEquals(1L, service.completeNode(1L, student).get("id"));

        jdbc.onList("FROM learning_path_nodes n JOIN learning_paths p", List.of(map("student_id", 4L, "course_id", 1L,
                "target_id", 8L, "target_type", "CHAPTER_ITEM", "path_id", 9L)));
        jdbc.onObject("FROM chapter_item_progress", 0L);
        jdbc.onObject("FROM chapter_quiz_sessions", 1L);
        assertEquals(1L, service.completeNode(1L, student).get("id"));

        jdbc.onList("FROM learning_path_nodes n JOIN learning_paths p", List.of(map("student_id", 4L, "course_id", 1L,
                "target_id", 8L, "target_type", "QUIZ", "path_id", 9L)));
        assertEquals(1L, service.completeNode(1L, student).get("id"));

        jdbc.onList("FROM learning_path_nodes n JOIN learning_paths p", List.of(map("student_id", 4L, "course_id", 1L,
                "target_id", 8L, "target_type", "RESOURCE", "path_id", 9L)));
        jdbc.onObject("FROM task_completions", 1L);
        assertEquals(1L, service.completeNode(1L, student).get("id"));

        jdbc.onList("FROM learning_path_nodes n JOIN learning_paths p", List.of(map("student_id", 4L, "course_id", 1L,
                "target_id", 8L, "target_type", "RESOURCE", "path_id", 9L)));
        jdbc.onObject("FROM task_completions", () -> {
            throw new RuntimeException("boom");
        });
        assertThrows(BusinessException.class, () -> service.completeNode(1L, student));
    }

    @Test
    void recordMasteryCoversInsertUpdateAndThreshold() {
        jdbc.onList("FROM student_mastery WHERE course_id=?", List.of());
        Map<String, Object> first = service.recordMastery(1L, 2L, 4L, true, 2);
        assertEquals(1, first.get("consecutiveCorrect"));
        assertEquals("TO_CONSOLIDATE", first.get("status"));

        jdbc.onList("FROM student_mastery WHERE course_id=?", List.of(map("id", 9L, "consecutive_correct", 1)));
        Map<String, Object> second = service.recordMastery(1L, 2L, 4L, true, 2);
        assertEquals(2, second.get("consecutiveCorrect"));
        assertEquals("MASTERED", second.get("status"));

        jdbc.onList("FROM student_mastery WHERE course_id=?", List.of(map("id", 9L, "consecutive_correct", 5)));
        Map<String, Object> reset = service.recordMastery(1L, 2L, 4L, false, 2);
        assertEquals(0, reset.get("consecutiveCorrect"));
        assertEquals("TO_CONSOLIDATE", reset.get("status"));
    }
}