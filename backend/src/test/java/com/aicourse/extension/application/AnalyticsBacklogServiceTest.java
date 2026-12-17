package com.aicourse.extension.application;

import com.aicourse.extension.support.FakeJdbc;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AnalyticsBacklogServiceTest {
    private final FakeJdbc jdbc = new FakeJdbc();
    private final CourseAccessControl access = mock(CourseAccessControl.class);
    private final AnalyticsBacklogService service = new AnalyticsBacklogService(jdbc, access, new ObjectMapper());
    private final Authentication teacher = new UsernamePasswordAuthenticationToken(2L, null,
            List.of(new SimpleGrantedAuthority("ROLE_TEACHER")));
    private final Authentication student = new UsernamePasswordAuthenticationToken(4L, null,
            List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));

    private Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }

    @Test
    void examAnalysisCoversEmptyAndRichAnalyticsWithAnomalies() {
        assertThrows(BusinessException.class, () -> service.examAnalysis(1L, teacher));
        jdbc.onList("FROM exam_papers WHERE id=?", List.of(map("id", 1L, "course_id", 1L, "title", "期中")));
        Map<String, Object> empty = service.examAnalysis(1L, teacher);
        assertEquals(0, empty.get("participantCount"));

        jdbc.onList("FROM exam_sessions WHERE exam_paper_id=?", List.of(
                map("id", 1L, "student_id", 1L, "total_score", 90, "answers", "{\"101\":\"A\",\"102\":\"B\",\"104\":\"X\",\"106\":\"Z\"}"),
                map("id", 2L, "student_id", 2L, "total_score", 60, "answers", "bad-json"),
                map("id", 3L, "student_id", 3L, "total_score", 30, "answers", null)));
        jdbc.onList("FROM exam_questions eq JOIN questions", List.of(
                map("question_id", 101L, "points", 5, "content", "Q1", "correct_answers", "A", "knowledge_points", "[\"KP1\"]", "difficulty", "EASY"),
                map("question_id", 102L, "points", 5, "content", "Q2", "correct_answers", "B", "knowledge_points", "KP1;KP2", "difficulty", "MEDIUM"),
                map("question_id", 103L, "points", 5, "content", "Q3", "correct_answers", "C", "knowledge_points", null, "difficulty", "HARD"),
                map("question_id", 104L, "points", 5, "content", "Q4", "correct_answers", "D", "knowledge_points", "bad[", "difficulty", "HARD"),
                map("question_id", 106L, "points", 5, "content", "Q6", "correct_answers", "C", "knowledge_points", "", "difficulty", "HARD")));
        Map<String, Object> out = service.examAnalysis(1L, teacher);
        assertEquals(3, out.get("participantCount"));
        assertEquals(4, ((List<?>) out.get("anomalies")).size());
        assertEquals(5, ((List<?>) out.get("questions")).size());
        assertTrue(((List<?>) out.get("knowledgeCoverage")).contains("KP1"));

        Map<String, Object> xlsx = service.examAnalysisXlsx(1L, teacher);
        assertTrue(((byte[]) xlsx.get("bytes")).length > 0);
    }

    @Test
    void courseReportCoversValidationDefaultDatesAndZeroCounters() {
        assertThrows(BusinessException.class, () -> service.generateCourseReport(1L, Map.of("periodType", "DAY"), teacher));
        jdbc.onObject("FROM course_enrollments WHERE course_id=? AND approval_status", 0L);
        jdbc.onObject("FROM learning_records", 0L);
        jdbc.onObject("FROM chapter_items WHERE course_id=? AND is_published=1", 0L);
        jdbc.onObject("FROM chapter_item_progress", 0L);
        jdbc.onObject("FROM submissions s JOIN tasks", 0L);
        jdbc.onObject("AVG(s.total_score)", (Object) null);
        jdbc.onObject("FROM ai_call_logs", 0L);
        jdbc.onList("SELECT student_id,final_score FROM course_enrollments", List.of(map("student_id", 4L)));

        Map<String, Object> week = service.generateCourseReport(1L, Map.of("periodType", "week"), teacher);
        Map<String, Object> metrics = (Map<String, Object>) week.get("metrics");
        assertEquals("未采集", metrics.get("activeStudents"));
        assertEquals("未采集", metrics.get("participationRate"));
        assertEquals("未采集", metrics.get("taskCompletionRate"));
        assertEquals("未采集", metrics.get("examAverage"));

        jdbc.onObject("FROM course_enrollments WHERE course_id=? AND approval_status", 10L);
        jdbc.onObject("FROM learning_records", 5L);
        jdbc.onObject("FROM chapter_items WHERE course_id=? AND is_published=1", 2L);
        jdbc.onObject("FROM chapter_item_progress", 4L);
        jdbc.onObject("AVG(s.total_score)", 82.345);
        jdbc.onObject("FROM ai_call_logs", 3L);
        Map<String, Object> month = service.generateCourseReport(1L, map("periodType", "month",
                "periodStart", "2026-01-01", "periodEnd", "2026-01-31"), teacher);
        Map<String, Object> m2 = (Map<String, Object>) month.get("metrics");
        assertEquals(10L, m2.get("enrolled"));
        assertEquals(82.35, m2.get("examAverage"));
        assertEquals(1, m2.get("riskStudents"));
    }

    @Test
    void reportsListExportAndThresholdsCoverBranches() {
        jdbc.onList("FROM course_operation_reports WHERE course_id=?", List.of(map("id", 1L)));
        assertEquals(1, service.listReports(1L, teacher).size());
        jdbc.onList("FROM course_operation_reports WHERE id=?", List.of());
        assertThrows(BusinessException.class, () -> service.reportXlsx(1L, teacher));
        jdbc.onList("FROM course_operation_reports WHERE id=?", List.of(map("id", 1L, "course_id", 1L,
                "payload", "{\"metrics\":{\"enrolled\":5}}")));
        assertTrue(((byte[]) service.reportXlsx(1L, teacher).get("bytes")).length > 0);
        jdbc.onList("FROM course_operation_reports WHERE id=?", List.of(map("id", 2L, "course_id", 1L, "payload", "bad")));
        assertTrue(((byte[]) service.reportXlsx(2L, teacher).get("bytes")).length > 0);

        jdbc.onList("FROM course_enrollments ce LEFT JOIN users u", List.of(
                map("student_id", 1L, "final_score", null),
                map("student_id", 2L, "final_score", 30),
                map("student_id", 3L, "final_score", 55),
                map("student_id", 4L, "final_score", 85)));
        jdbc.onList("FROM course_risk_thresholds WHERE course_id=?", List.of());
        Map<String, Object> noThr = service.classAnalytics(1L, 7L, teacher);
        assertEquals(1, ((Number) ((Map<?, ?>) noThr.get("riskSummary")).get("WARN")).intValue());
        assertEquals(1, ((Number) ((Map<?, ?>) noThr.get("riskSummary")).get("CRITICAL")).intValue());
        assertNotNull(noThr.get("average"));

        jdbc.onList("FROM course_risk_thresholds WHERE course_id=?", List.of(
                map("dimension", "FINAL_SCORE", "warn_value", 70, "critical_value", 50)));
        FakeJdbc emptyJdbc = new FakeJdbc();
        emptyJdbc.onList("FROM course_enrollments ce LEFT JOIN users u", List.of());
        AnalyticsBacklogService emptyService = new AnalyticsBacklogService(emptyJdbc, access, new ObjectMapper());
        assertNull(emptyService.classAnalytics(1L, 7L, teacher).get("average"));

        assertThrows(BusinessException.class, () -> service.saveThresholds(1L, Map.of("items", List.of()), teacher));
        assertThrows(BusinessException.class, () -> service.saveThresholds(1L,
                Map.of("items", List.of(Map.of("dimension", "FINAL_SCORE", "warn", 50, "critical", 60))), teacher));
        jdbc.onList("SELECT * FROM course_risk_thresholds WHERE course_id=?", List.of(map("dimension", "FINAL_SCORE")));
        Map<String, Object> saved = service.saveThresholds(1L,
                Map.of("items", List.of(Map.of("dimension", "final_score", "warn", 60, "critical", 45))), teacher);
        assertEquals(1L, saved.get("courseId"));
    }

    @Test
    void discussionAndWordCloudCoverValidationAndBranches() {
        assertThrows(BusinessException.class, () -> service.acceptPost(1L, teacher));
        jdbc.onList("FROM discussion_posts p JOIN discussion_topics t", List.of(map("id", 1L, "course_id", 1L)));
        jdbc.onMap("FROM discussion_posts WHERE id=?", map("id", 1L, "is_accepted", 1));
        assertEquals(1, service.acceptPost(1L, teacher).get("is_accepted"));

        assertThrows(BusinessException.class, () -> service.wordCloud(1L, teacher));
        jdbc.onList("FROM discussion_topics WHERE id=?", List.of(map("course_id", 1L, "title", "计算机网络", "content", "这是这个我们")));
        jdbc.onList("SELECT content FROM discussion_posts WHERE topic_id=?", List.of(map("content", "计算机网络 abc")));
        assertNotNull(service.wordCloud(1L, teacher).get("words"));
        jdbc.onObject("FROM course_enrollments WHERE course_id=? AND student_id=?", 0);
        assertThrows(BusinessException.class, () -> service.wordCloud(1L, student));
        jdbc.onObject("FROM course_enrollments WHERE course_id=? AND student_id=?", 1);
        assertNotNull(service.wordCloud(1L, student).get("words"));

        jdbc.onList("FROM discussion_rules WHERE course_id=?", List.of());
        assertEquals(2, service.getDiscussionRules(1L, teacher).get("minChars"));
        jdbc.onList("FROM discussion_rules WHERE course_id=?", List.of(map("min_chars", 3)));
        assertEquals(3, service.getDiscussionRules(1L, teacher).get("min_chars"));

        assertThrows(BusinessException.class, () -> service.saveDiscussionRules(1L, Map.of("minChars", 0), teacher));
        assertThrows(BusinessException.class, () -> service.saveDiscussionRules(1L, Map.of("minChars", 5, "maxChars", 4), teacher));
        assertThrows(BusinessException.class, () -> service.saveDiscussionRules(1L, Map.of("dailyPostLimit", 0), teacher));
        assertThrows(BusinessException.class, () -> service.saveDiscussionRules(1L, Map.of("duplicateThreshold", 0.1), teacher));
        assertThrows(BusinessException.class, () -> service.saveDiscussionRules(1L, Map.of("duplicateThreshold", 1.5), teacher));
        jdbc.onMap("SELECT * FROM discussion_rules WHERE course_id=?", map("min_chars", 2));
        assertNotNull(service.saveDiscussionRules(1L, Map.of(), teacher));
        assertNotNull(service.saveDiscussionRules(1L, map("minChars", 2, "maxChars", 100, "dailyPostLimit", 5, "duplicateThreshold", 0.8), teacher));
    }

    @Test
    void checkDiscussionPostCoversLengthLimitAndDuplicateViolations() {
        jdbc.onList("FROM discussion_rules WHERE course_id=?", List.of());
        jdbc.onObject("FROM discussion_posts WHERE author_id=? AND created_at>=CURDATE()", 0L);
        jdbc.onList("SELECT content FROM discussion_posts WHERE author_id=? ORDER BY id DESC", List.of());
        Map<String, Object> shortOut = service.checkDiscussionPost(1L, Map.of("content", "a"), student);
        assertEquals(false, shortOut.get("allowed"));
        assertTrue(((List<?>) shortOut.get("violations")).size() >= 1);

        jdbc.onList("FROM discussion_rules WHERE course_id=?", List.of(map("min_chars", 1, "max_chars", 20,
                "daily_post_limit", 2, "duplicate_threshold", 0.9)));
        jdbc.onObject("FROM discussion_posts WHERE author_id=? AND created_at>=CURDATE()", 5L);
        jdbc.onList("SELECT content FROM discussion_posts WHERE author_id=? ORDER BY id DESC",
                List.of(map("content", "网络学习总结"), map("content", "")));
        Map<String, Object> out = service.checkDiscussionPost(1L, Map.of("content", "网络学习总结"), student);
        assertEquals(2, ((List<?>) out.get("violations")).size());
        assertNotNull(service.checkDiscussionPost(1L, Map.of("content", "这是超过二十个字符的长内容用于测试上限测试内容"), student).get("allowed"));
    }

    @Test
    void rushCoverConfigureJoinLeaderboardAndRandomPick() {
        assertThrows(BusinessException.class, () -> service.configureRush(1L, Map.of(), teacher));
        jdbc.onList("FROM classroom_rush_activities WHERE id=?", List.of(map("course_id", 1L, "round", 1)));
        assertThrows(BusinessException.class, () -> service.configureRush(1L, Map.of(), teacher));
        assertThrows(BusinessException.class, () -> service.configureRush(1L, Map.of("scoreRule", List.of(), "round", 1), teacher));
        assertThrows(BusinessException.class, () -> service.configureRush(1L,
                Map.of("scoreRule", List.of(Map.of("rank", 1, "score", 10)), "round", 0), teacher));
        jdbc.onMap("FROM classroom_rush_activities WHERE id=?", map("id", 1L));
        assertNotNull(service.configureRush(1L, map("scoreRule", List.of(Map.of("rank", 1, "score", 10)), "round", null), teacher));
        assertNotNull(service.configureRush(1L, map("scoreRule", List.of(Map.of("rank", 1, "score", 10)), "round", 2, "parentId", 9), teacher));

        jdbc.onList("SELECT * FROM classroom_rush_activities WHERE id=?", List.of());
        assertThrows(BusinessException.class, () -> service.joinRush(1L, student));
        jdbc.onList("SELECT * FROM classroom_rush_activities WHERE id=?", List.of(map("round", 1,
                "score_rule", "[{\"rank\":2,\"score\":5}]")));
        jdbc.onObject("FROM classroom_rush_participants WHERE activity_id=? AND student_id=?", 1);
        jdbc.onMap("SELECT * FROM classroom_rush_participants WHERE activity_id=? AND student_id=?", map("id", 1L));
        assertNotNull(service.joinRush(1L, student));
        jdbc.onObject("FROM classroom_rush_participants WHERE activity_id=? AND student_id=?", 0);
        jdbc.onObject("FROM classroom_rush_participants WHERE activity_id=? AND round=?", 1);
        assertNotNull(service.joinRush(1L, student));
        jdbc.onList("SELECT * FROM classroom_rush_activities WHERE id=?", List.of(map("round", null, "score_rule", "bad")));
        assertNotNull(service.joinRush(1L, student));

        jdbc.onList("SELECT course_id FROM classroom_rush_activities WHERE id=?", List.of(map("course_id", 1L)));
        jdbc.onList("FROM classroom_rush_participants r LEFT JOIN users u", List.of(map("id", 1L)));
        assertEquals(1, service.rushLeaderboard(1L, teacher).size());
        jdbc.onList("SELECT course_id FROM classroom_rush_activities WHERE id=?", List.of());
        assertThrows(BusinessException.class, () -> service.rushLeaderboard(1L, teacher));

        jdbc.onList("SELECT student_id FROM course_enrollments WHERE course_id=?", List.of());
        assertThrows(BusinessException.class, () -> service.randomPick(1L, Map.of(), teacher));
        jdbc.onList("SELECT student_id FROM course_enrollments WHERE course_id=?", List.of(map("student_id", 4L)));
        jdbc.onMap("FROM random_student_picks WHERE id=LAST_INSERT_ID()", map("id", 1L));
        assertNotNull(service.randomPick(1L, Map.of("teachingClassId", 7L), teacher));
        jdbc.onList("SELECT student_id FROM course_enrollments WHERE course_id=? AND teaching_class_id=?", List.of(map("student_id", 4L)));
        assertNotNull(service.randomPick(1L, map("teachingClassId", 7L, "activityId", 2L, "round", 3), teacher));
        assertNotNull(service.randomPick(1L, Map.of(), teacher));

        jdbc.onList("FROM random_student_picks WHERE id=?", List.of());
        assertThrows(BusinessException.class, () -> service.scorePick(1L, Map.of("score", 10), teacher));
        jdbc.onList("FROM random_student_picks WHERE id=?", List.of(map("id", 1L, "course_id", 1L)));
        jdbc.onMap("SELECT * FROM random_student_picks WHERE id=?", map("id", 1L, "score", 10));
        assertEquals(10, service.scorePick(1L, Map.of("score", 10, "note", "好"), teacher).get("score"));
    }

    @Test
    void taskGroupModeGradeResourcesStatsAndRecommendations() {
        assertThrows(BusinessException.class, () -> service.setTaskGroupMode(1L, Map.of("groupMode", "GROUP"), teacher));
        jdbc.onList("SELECT course_id FROM tasks WHERE id=?", List.of());
        assertThrows(BusinessException.class, () -> service.setTaskGroupMode(1L, Map.of("groupMode", "GROUP"), teacher));
        jdbc.onList("SELECT course_id FROM tasks WHERE id=?", List.of(map("course_id", 1L)));
        assertThrows(BusinessException.class, () -> service.setTaskGroupMode(1L, Map.of("groupMode", "BAD"), teacher));
        jdbc.onObject("SELECT COUNT(*) FROM course_groups WHERE id=? AND course_id=?", 0);
        assertThrows(BusinessException.class, () -> service.setTaskGroupMode(1L, Map.of("groupMode", "GROUP", "groupId", 5), teacher));
        jdbc.onObject("SELECT COUNT(*) FROM course_groups WHERE id=? AND course_id=?", 1);
        jdbc.onMap("SELECT id,group_mode,group_id FROM tasks WHERE id=?", map("id", 1L));
        assertNotNull(service.setTaskGroupMode(1L, Map.of("groupMode", "group", "groupId", 5), teacher));
        assertNotNull(service.setTaskGroupMode(1L, Map.of("groupMode", "INDIVIDUAL"), teacher));

        jdbc.onList("SELECT course_id,max_score FROM tasks WHERE id=?", List.of());
        assertThrows(BusinessException.class, () -> service.gradeByGroup(1L, 2L, Map.of("score", 80), teacher));
        jdbc.onList("SELECT course_id,max_score FROM tasks WHERE id=?", List.of(map("course_id", 1L, "max_score", null)));
        assertThrows(BusinessException.class, () -> service.gradeByGroup(1L, 2L, Map.of("score", -1), teacher));
        assertThrows(BusinessException.class, () -> service.gradeByGroup(1L, 2L, Map.of("score", 101), teacher));
        jdbc.onList("SELECT student_id FROM course_group_members WHERE group_id=?", List.of(map("student_id", 4L), map("student_id", 5L)));
        Map<String, Object> graded = service.gradeByGroup(1L, 2L, map("score", 80, "feedback", "ok"), teacher);
        assertEquals(2, graded.get("updated"));
        jdbc.onList("SELECT student_id FROM course_group_members WHERE group_id=?", List.of());
        assertEquals(0, service.gradeByGroup(1L, 2L, Map.of("score", 80), teacher).get("updated"));

        jdbc.onList("FROM knowledge_point_resources kpr", List.of(map("resource_id", 1L)));
        assertEquals(1, service.recommendResources(1L, student).size());
        jdbc.onList("FROM wrong_questions w JOIN", List.of(map("resource_id", 2L)));
        assertEquals(2L, service.recommendResources(1L, student).get(0).get("resource_id"));
        jdbc.onObject("FROM resource_recommendation_clicks", 3L);
        assertEquals(3L, service.clickRecommendation(1L, Map.of("resourceId", 2L), student).get("resourceClicks"));
        jdbc.onObject("FROM resource_recommendation_clicks", (Object) null);
        assertEquals(0L, service.clickRecommendation(1L, Map.of("resourceId", 2L), student).get("resourceClicks"));

        jdbc.onList("FROM questions WHERE course_id=? AND is_active=1", List.of(map("id", 1L)));
        assertEquals(1, service.questionStats(1L, teacher).size());
    }
}