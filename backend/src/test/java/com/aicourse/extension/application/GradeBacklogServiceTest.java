package com.aicourse.extension.application;

import com.aicourse.assessment.domain.GradeService;
import com.aicourse.assessment.model.FinalGradeVO;
import com.aicourse.assessment.model.GradeComponentDetailVO;
import com.aicourse.extension.support.FakeJdbc;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GradeBacklogServiceTest {
    private final FakeJdbc jdbc = new FakeJdbc();
    private final GradeService gradeService = mock(GradeService.class);
    private final CourseAccessControl access = mock(CourseAccessControl.class);
    private final GradeBacklogService service = new GradeBacklogService(jdbc, gradeService, access, new ObjectMapper());
    private final Authentication auth = new UsernamePasswordAuthenticationToken(2L, null,
            List.of(new SimpleGrantedAuthority("ROLE_TEACHER")));

    @Test
    void publishGradesRequiresPolicyAndCoversFreezeBranches() {
        assertThrows(BusinessException.class, () -> service.publishGrades(1L, 3, auth));
        FinalGradeVO row = new FinalGradeVO();
        row.setStudentId(4L);
        row.setFinalScore(new BigDecimal("84.00"));
        List<GradeComponentDetailVO> comps = new ArrayList<>();
        comps.add(new GradeComponentDetailVO("homework", "作业", 40, new BigDecimal("90"), null, true));
        comps.add(new GradeComponentDetailVO("exam", "考试", 60, new BigDecimal("80"), null, true));
        row.setComponents(comps);
        when(gradeService.courseReport(1L)).thenReturn(List.of(row));
        jdbc.onList("FROM grade_policies WHERE course_id=?", List.of(Map.of("id", 9L)))
                .onList("FROM grade_items", List.of(Map.of("student_id", 4L, "total", 88.5, "components", "[]", "teaching_class_id", 7L)))
                .onList("FROM course_enrollments WHERE course_id=? ORDER BY id DESC",
                        List.of(Map.of("student_id", 4L, "teaching_class_id", 7L)))
                .onObject("SELECT publish_status FROM grade_policies", "PUBLISHED");
        Map<String, Object> out = service.publishGrades(1L, 3, auth);
        assertEquals(9L, out.get("policyId"));
        assertEquals(1, out.get("snapshotCount"));
        assertNotNull(out.get("freezeAt"));
        assertTrue(jdbc.updateCalls().stream().anyMatch(call -> String.valueOf(call[0]).contains("INSERT INTO grade_final_snapshots")));
        Map<String, Object> noFreeze = service.publishGrades(1L, null, auth);
        assertNull(noFreeze.get("freezeAt"));
        Map<String, Object> zeroFreeze = service.publishGrades(1L, 0, auth);
        assertNull(zeroFreeze.get("freezeAt"));
    }

    @Test
    void changeFreezeCoversFrozenAndUnfreeze() {
        jdbc.onObject("SELECT id FROM grade_policies WHERE course_id=?", 9L);
        assertEquals("FROZEN", service.changeFreeze(1L, true, auth).get("status"));
        assertEquals("PUBLISHED", service.changeFreeze(1L, false, auth).get("status"));
    }

    @Test
    void snapshotsAndMySnapshotCoverEmptyAndFrozen() {
        jdbc.onList("FROM grade_final_snapshots WHERE course_id=? AND student_id=? ORDER BY snapshot_at", List.of(Map.of("id", 1L)));
        assertEquals(1, service.snapshots(1L, 4L, auth).size());
        jdbc.onList("FROM grade_final_snapshots s join", List.of());
        jdbc.onList("FROM grade_final_snapshots s JOIN", List.of());
        assertThrows(BusinessException.class, () -> service.mySnapshot(1L, auth));
        jdbc.onList("FROM grade_final_snapshots s JOIN", List.of(Map.of("id", 2L, "total", 90)));
        jdbc.onObject("SELECT publish_status FROM grade_policies", "FROZEN");
        Map<String, Object> out = service.mySnapshot(1L, auth);
        assertEquals("FROZEN", out.get("frozen"));
    }

    @Test
    void exportXlsxCoversClassFilterNullFieldsAndFailure() {
        FinalGradeVO full = new FinalGradeVO();
        full.setStudentId(4L);
        full.setStudentName("张三");
        full.setFinalScore(new BigDecimal("88.50"));
        full.setWarnings(List.of("缺评"));
        List<GradeComponentDetailVO> comps = new ArrayList<>();
        comps.add(new GradeComponentDetailVO("homework", "作业", 30, new BigDecimal("90"), null, true));
        comps.add(new GradeComponentDetailVO("exam", null, 70, null, null, false));
        full.setComponents(comps);
        FinalGradeVO sparse = new FinalGradeVO();
        sparse.setStudentId(5L);
        sparse.setComponents(null);
        when(gradeService.courseReport(1L)).thenReturn(List.of(full, sparse));
        jdbc.onList("FROM course_enrollments WHERE course_id=?", List.of(
                Map.of("student_id", 4L, "teaching_class_id", 7L),
                Map.of("student_id", 5L)));

        Map<String, Object> out = service.exportXlsx(1L, 7L, auth);
        assertEquals("grades-course-1-class-7.xlsx", out.get("fileName"));
        assertTrue(((byte[]) out.get("bytes")).length > 0);
        Map<String, Object> all = service.exportXlsx(1L, null, auth);
        assertEquals("grades-course-1.xlsx", all.get("fileName"));

        when(gradeService.courseReport(1L)).thenReturn(null);
        assertThrows(BusinessException.class, () -> service.exportXlsx(1L, null, auth));
    }

    @Test
    void appealsCoverListCreateValidateHandle() {
        jdbc.onList("FROM grade_appeals WHERE course_id=?", List.of(Map.of("id", 1L)));
        assertEquals(1, service.listAppeals(1L, auth).size());
        assertThrows(BusinessException.class, () -> service.createAppeal(1L, Map.of(), auth));
        jdbc.onMap("SELECT * FROM grade_appeals WHERE id=?", Map.of("id", 1000L));
        Map<String, Object> created = service.createAppeal(1L, Map.of("reason", "分数不对", "component", "exam"), auth);
        assertEquals(1000L, created.get("id"));

        jdbc.onList("FROM grade_appeals WHERE id=?", List.of());
        assertThrows(BusinessException.class, () -> service.handleAppeal(1L, Map.of("status", "ACCEPTED"), auth));
        jdbc.onList("FROM grade_appeals WHERE id=?", List.of(Map.of("id", 1L, "course_id", 1L)));
        assertThrows(BusinessException.class, () -> service.handleAppeal(1L, Map.of("status", "BAD"), auth));
        jdbc.onMap("SELECT * FROM grade_appeals WHERE id=?", Map.of("id", 1L, "status", "ACCEPTED"));
        assertEquals("ACCEPTED", service.handleAppeal(1L, Map.of("status", "accepted", "result", "同意"), auth).get("status"));
    }

    @Test
    void classReportAttendanceAndMarkAttendance() {
        FinalGradeVO row = new FinalGradeVO();
        row.setStudentId(4L);
        row.setStudentName("王志远");
        row.setFinalScore(new BigDecimal("84.00"));
        when(gradeService.courseReport(1L)).thenReturn(List.of(row));
        jdbc.onList("FROM course_enrollments WHERE course_id=? ORDER BY id DESC",
                List.of(Map.of("student_id", 4L, "teaching_class_id", 7L)));
        List<?> students = (List<?>) service.classReport(1L, 7L, auth).get("students");
        assertEquals(1, students.size());
        assertEquals(new BigDecimal("84.00"), ((Map<?, ?>) students.get(0)).get("total"));
        assertEquals(0, ((List<?>) service.classReport(1L, 8L, auth).get("students")).size());

        assertThrows(BusinessException.class, () -> service.attendance(1L, auth));
        jdbc.onList("WHERE s.id=?", List.of(Map.of("id", 8L, "course_id", 1L)))
                .onList("FROM exam_attendance WHERE session_id=?", List.of(Map.of("student_id", 5L, "status", "ABSENT", "reason", "病假")))
                .onList("FROM course_enrollments ce LEFT JOIN users u", List.of(
                        new java.util.LinkedHashMap<>(Map.of("student_id", 4L)),
                        new java.util.LinkedHashMap<>(Map.of("student_id", 5L))));
        List<Map<String, Object>> att = service.attendance(8L, auth);
        assertEquals("PRESENT", att.get(0).get("status"));
        assertEquals("ABSENT", att.get(1).get("status"));
        assertEquals("病假", att.get(1).get("reason"));

        assertEquals(0, service.markAttendance(8L, Map.of("records", "bad"), auth).get("updated"));
        assertEquals(1, service.markAttendance(8L, Map.of("records", List.of(Map.of("studentId", 4L, "status", "present"))), auth).get("updated"));
        assertThrows(BusinessException.class, () -> service.markAttendance(8L,
                Map.of("records", List.of(Map.of("studentId", 4L, "status", "BAD"))), auth));
    }

    @Test
    void createMakeupCoversMissingSourceAndDefaultOrExplicitStudent() {
        assertThrows(BusinessException.class, () -> service.createMakeup(8L, Map.of(), auth));
        jdbc.onList("WHERE s.id=?", List.of(
                Map.of("id", 8L, "course_id", 1L, "student_id", 4L, "exam_paper_id", 3L, "teaching_class_id", 7L)))
                .onObject("SELECT COALESCE(MAX(attempt_number),0) FROM exam_sessions", 2)
                .onMap("SELECT * FROM exam_sessions WHERE id=?", Map.of("id", 1000L));
        assertEquals(1000L, service.createMakeup(8L, Map.of(), auth).get("id"));
        assertEquals(1000L, service.createMakeup(8L, Map.of("studentId", 5L), auth).get("id"));
    }

    @Test
    void aggregateCoversEmptyLastAndMaxRules() {
        jdbc.onList("FROM exam_papers WHERE id=?", List.of()).onMap("SELECT * FROM exam_papers WHERE id=?", new java.util.LinkedHashMap<>());
        jdbc.onList("SELECT course_id, makeup_aggregate FROM exam_papers WHERE id=?", List.of());
        assertThrows(BusinessException.class, () -> service.aggregate(3L, 4L, auth));
        jdbc.onList("SELECT course_id, makeup_aggregate FROM exam_papers WHERE id=?", List.of(Map.of("course_id", 1L, "makeup_aggregate", "LAST")));
        jdbc.onList("FROM exam_sessions WHERE exam_paper_id=? AND student_id", List.of());
        Map<String, Object> empty = service.aggregate(3L, 4L, auth);
        assertNull(empty.get("score"));
        assertEquals(0, empty.get("sessionCount"));

        jdbc.onList("FROM exam_sessions WHERE exam_paper_id=? AND student_id", List.of(
                Map.of("id", 1L, "total_score", 70), Map.of("id", 2L, "total_score", 90)));
        assertEquals(90.0, service.aggregate(3L, 4L, auth).get("score"));

        jdbc.onList("SELECT course_id, makeup_aggregate FROM exam_papers WHERE id=?", List.of(Map.of("course_id", 1L, "makeup_aggregate", "MAX")));
        assertEquals(90.0, service.aggregate(3L, 4L, auth).get("score"));
    }
}