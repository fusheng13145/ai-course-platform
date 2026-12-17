package com.aicourse.extension.application;

import com.aicourse.course.domain.CourseCollaborationService;
import com.aicourse.course.model.CourseHandoverRecord;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlatformBacklogServiceTest {
    private final FakeJdbc jdbc = new FakeJdbc();
    private final CourseAccessControl access = mock(CourseAccessControl.class);
    private final CourseCollaborationService collaboration = mock(CourseCollaborationService.class);
    private final PlatformBacklogService service = new PlatformBacklogService(jdbc, access, new ObjectMapper(), collaboration);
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
    void catalogDetailAndJoinApplicationsCoverBranches() {
        jdbc.onList("FROM course_definitions d", List.of(map("id", 1L)));
        assertEquals(1, service.catalog("网络", "CS", "EASY").size());
        assertEquals(1, service.catalog(" ", null, "").size());
        assertEquals(1, service.catalog(null, null, null).size());

        PlatformBacklogService emptyService = new PlatformBacklogService(new FakeJdbc(), access, new ObjectMapper(), collaboration);
        assertThrows(BusinessException.class, () -> emptyService.catalogDetail(1L));
        jdbc.onList("FROM course_definitions d LEFT JOIN colleges", List.of(map("id", 1L)));
        jdbc.onList("FROM courses WHERE definition_id=?", List.of(map("id", 2L)));
        assertEquals(1L, service.catalogDetail(1L).get("id"));

        assertThrows(BusinessException.class, () -> emptyService.applyJoin(1L, Map.of("reason", "想学"), student));
        jdbc.onList("SELECT id FROM courses WHERE id=?", List.of());
        jdbc.onList("SELECT id FROM courses WHERE definition_id=?", List.of(map("id", 3L)));
        jdbc.onObject("course_join_applications", 1);
        assertThrows(BusinessException.class, () -> service.applyJoin(1L, Map.of(), student));
        jdbc.onObject("course_join_applications", 0);
        jdbc.onObject("course_enrollments", 1);
        assertThrows(BusinessException.class, () -> service.applyJoin(1L, Map.of(), student));
        jdbc.onObject("course_enrollments", 0);
        jdbc.onMap("SELECT * FROM course_join_applications WHERE id=LAST_INSERT_ID", map("id", 1L));
        assertNotNull(service.applyJoin(1L, Map.of("reason", "想学"), student));
        jdbc.onList("SELECT id FROM courses WHERE id=?", List.of(map("id", 1L)));
        assertNotNull(service.applyJoin(1L, Map.of(), student));

        jdbc.onList("WHERE student_id=? ORDER BY id DESC", List.of(map("id", 1L)));
        assertEquals(1, service.myApplications(student).size());
        jdbc.onList("FROM course_join_applications a LEFT JOIN users u", List.of(map("id", 1L)));
        assertEquals(1, service.courseApplications(1L, teacher).size());
    }

    @Test
    void reviewApplicationCoversApproveRejectNoClassAndExistingEnrollment() {
        assertThrows(BusinessException.class, () -> service.reviewApplication(1L, Map.of("status", "APPROVED"), teacher));
        jdbc.onList("FROM course_join_applications WHERE id=?", List.of(map("id", 1L, "course_id", 1L, "student_id", 4L)));
        assertThrows(BusinessException.class, () -> service.reviewApplication(1L, Map.of("status", "BAD"), teacher));
        jdbc.onObject("course_enrollments", 1);
        jdbc.onMap("SELECT * FROM course_join_applications WHERE id=?", map("id", 1L, "status", "APPROVED"));
        assertEquals("APPROVED", service.reviewApplication(1L, Map.of("status", "approved", "note", "ok"), teacher).get("status"));
        jdbc.onObject("course_enrollments", 0);
        jdbc.onList("SELECT id FROM teaching_classes", List.of());
        assertThrows(BusinessException.class, () -> service.reviewApplication(1L, Map.of("status", "APPROVED"), teacher));
        jdbc.onList("SELECT id FROM teaching_classes", List.of(map("id", 7L)));
        assertNotNull(service.reviewApplication(1L, Map.of("status", "APPROVED"), teacher));
        jdbc.onMap("SELECT * FROM course_join_applications WHERE id=?", map("id", 1L, "status", "REJECTED"));
        assertEquals("REJECTED", service.reviewApplication(1L, Map.of("status", "REJECTED"), teacher).get("status"));
    }

    @Test
    void pushSubscriptionCoversListAndKeysBranches() {
        assertThrows(BusinessException.class, () -> service.subscribePush(Map.of("endpoint", " "), student));
        jdbc.onMap("FROM push_subscriptions WHERE endpoint=?", map("id", 1L, "user_id", 4L));
        Map<String, Object> withKeys = map("endpoint", "https://push/1", "keys", map("p256dh", "k", "auth", "a"),
                "categories", List.of("A", "B"));
        assertNotNull(service.subscribePush(withKeys, student));
        Map<String, Object> flat = map("endpoint", "https://push/2", "p256dh", "k2", "auth", "a2", "categories", "bad");
        assertNotNull(service.subscribePush(flat, student));
        assertEquals(1, service.unsubscribePush(Map.of("endpoint", "https://push/1"), student).get("disabled"));
        jdbc.onList("FROM push_subscriptions WHERE user_id=?", List.of(map("id", 1L)));
        assertEquals(1, service.myPushSubscriptions(student).size());
        jdbc.onObject("FROM push_subscriptions WHERE enabled=1", 5L);
        assertEquals(5L, service.pushStatus(student).get("enabledSubscriptions"));
        jdbc.onObject("FROM push_subscriptions WHERE enabled=1", (Object) null);
        assertEquals(0L, service.pushStatus(student).get("mine"));
    }

    @Test
    void groupConfigureJoinAndAttachmentsCoverBranches() {
        assertThrows(BusinessException.class, () -> service.configureGroup(1L, Map.of(), teacher));
        jdbc.onList("FROM course_groups WHERE id=?", List.of(map("course_id", 1L)));
        jdbc.onObject("FROM course_group_members WHERE group_id=? AND student_id=?", 0);
        assertThrows(BusinessException.class, () -> service.configureGroup(1L, Map.of("leaderId", 4L), teacher));
        jdbc.onObject("FROM course_group_members WHERE group_id=? AND student_id=?", 1);
        jdbc.onMap("SELECT * FROM course_groups WHERE id=?", map("id", 1L));
        assertNotNull(service.configureGroup(1L, map("leaderId", 4L, "teachingClassId", 7L, "maxMembers", 5), teacher));
        assertNotNull(service.configureGroup(1L, Map.of(), teacher));

        jdbc.onList("SELECT * FROM course_groups WHERE id=?", List.of());
        assertThrows(BusinessException.class, () -> service.selfJoinGroup(1L, student));
        jdbc.onList("SELECT * FROM course_groups WHERE id=?", List.of(map("course_id", 1L, "max_members", 2)));
        jdbc.onObject("FROM course_group_members m JOIN course_groups g2", 1);
        assertThrows(BusinessException.class, () -> service.selfJoinGroup(1L, student));
        jdbc.onObject("FROM course_group_members m JOIN course_groups g2", 0);
        jdbc.onObject("FROM course_group_members WHERE group_id=?", 2);
        assertThrows(BusinessException.class, () -> service.selfJoinGroup(1L, student));
        jdbc.onObject("FROM course_group_members WHERE group_id=?", 1);
        jdbc.onMap("SELECT * FROM course_groups WHERE id=?", map("id", 1L));
        assertNotNull(service.selfJoinGroup(1L, student));
        jdbc.onList("SELECT * FROM course_groups WHERE id=?", List.of(map("course_id", 1L)));
        assertNotNull(service.selfJoinGroup(1L, student));

        jdbc.onList("SELECT course_id FROM tasks WHERE id=?", List.of());
        assertThrows(BusinessException.class, () -> service.submitGroupAttachment(1L, 2L, Map.of(), student));
        jdbc.onList("SELECT course_id FROM tasks WHERE id=?", List.of(map("course_id", 1L)));
        jdbc.onObject("FROM course_group_members WHERE group_id=? AND student_id=?", 0);
        assertThrows(BusinessException.class, () -> service.submitGroupAttachment(1L, 2L, Map.of(), student));
        jdbc.onObject("FROM course_group_members WHERE group_id=? AND student_id=?", 1);
        jdbc.onMap("FROM group_task_submissions WHERE task_id=?", map("id", 1L));
        assertNotNull(service.submitGroupAttachment(1L, 2L, Map.of("content", "完成", "attachmentUrls", List.of("u")), student));
        assertNotNull(service.submitGroupAttachment(1L, 2L, Map.of("attachmentUrls", "bad"), student));
    }

    @Test
    void peerWeightsCoverAllInvalidOperandsAndValidDefaults() {
        assertThrows(BusinessException.class, () -> service.savePeerWeights(1L, Map.of(), teacher));
        jdbc.onList("FROM tasks WHERE id=?", List.of(map("course_id", 1L)));
        jdbc.onMap("FROM peer_review_configs WHERE task_id=?", map("id", 1L));
        for (Map<String, Object> bad : List.of(
                map("teacherWeight", 50),
                map("selfWeight", -1, "peerWeight", 1, "teacherWeight", 100),
                map("peerWeight", -1, "teacherWeight", 101),
                map("groupWeight", -1, "teacherWeight", 101),
                map("intergroupWeight", -1, "teacherWeight", 101),
                map("teacherWeight", -1, "peerWeight", 101))) {
            assertThrows(BusinessException.class, () -> service.savePeerWeights(1L, bad, teacher));
        }
        assertNotNull(service.savePeerWeights(1L, Map.of(), teacher));
        assertNotNull(service.savePeerWeights(1L, map("selfWeight", 10, "peerWeight", 20, "groupWeight", 10,
                "intergroupWeight", 10, "teacherWeight", 50), teacher));
    }

    @Test
    void qtiExportImportAndLtiScormCoverBranches() {
        assertThrows(BusinessException.class, () -> service.exportQti(1L, teacher));
        jdbc.onList("SELECT course_id,title FROM exam_papers WHERE id=?", List.of(map("course_id", 1L, "title", "A&B")));
        jdbc.onList("FROM exam_questions eq JOIN questions q", List.of(
                map("id", 1L, "content", "<题>", "options", null, "correct_answers", "A"),
                map("id", 2L, "content", "题2", "options", "[{\"label\":\"L\"},{\"content\":\"C\"},{\"text\":\"T\"},{\"x\":1},null,\"S\"]", "correct_answers", "A,B"),
                map("id", 3L, "content", "题3", "options", "[bad", "correct_answers", null),
                map("id", 4L, "content", "题4", "options", "A;B\nC", "correct_answers", "B")));
        Map<String, Object> qti = service.exportQti(1L, teacher);
        String xml = new String((byte[]) qti.get("xml"), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(xml.contains("qti-paper-1.xml") || xml.contains("assessmentTest"));

        assertThrows(BusinessException.class, () -> service.importQti(1L, "<bad", teacher));
        String validXml = "<assessmentTest>"
                + "<assessmentItem><itemBody><choiceInteraction><prompt>Q1</prompt><simpleChoice>A</simpleChoice><simpleChoice>B</simpleChoice></choiceInteraction></itemBody>"
                + "<responseDeclaration><correctResponse><value>A</value></correctResponse></responseDeclaration></assessmentItem>"
                + "<assessmentItem><prompt> </prompt></assessmentItem>"
                + "<assessmentItem><prompt>Q2</prompt><responseDeclaration><correctResponse><value></value></correctResponse></responseDeclaration></assessmentItem>"
                + "</assessmentTest>";
        assertEquals(2, service.importQti(1L, validXml, teacher).get("imported"));
        assertEquals(0, service.importQti(1L, "<assessmentTest/>", teacher).get("imported"));

        assertEquals("default", service.ltiDeepLinking(1L, teacher).get("deploymentId"));
        Map<String, Object> lti = service.ltiScoreReturn(1L, map("studentId", 4L, "score", 80, "maxScore", 100), teacher);
        assertEquals("QUEUED", lti.get("status"));
        assertEquals(0, service.scormImport(1L, Map.of("items", "bad"), teacher).get("items"));
        assertEquals(1, service.scormImport(1L, Map.of("items", List.of("bad", Map.of("identifier", " "), Map.of("identifier", "i1"))), teacher).get("items"));
    }

    @Test
    void syncRosterCoversAdaptersErrorsStatusesAndInsertBranches() {
        assertThrows(BusinessException.class, () -> service.syncRoster(1L, Map.of("adapter", "BAD"), teacher));
        jdbc.onMap("FROM integration_sync_jobs", map("id", 1000L));
        jdbc.updateResult(1);
        assertEquals("SUCCEEDED", service.syncRoster(1L, Map.of("adapter", "file"), teacher).get("status"));
        assertEquals("FAILED", service.syncRoster(1L, Map.of("adapter", "DB",
                "rows", List.of(Map.of("studentNo", " "))), teacher).get("status"));

        AtomicInteger userCall = new AtomicInteger();
        jdbc.onList("FROM users WHERE student_id=? AND role='STUDENT'", () -> switch (userCall.getAndIncrement()) {
            case 0 -> List.of();
            default -> List.of(Map.of("id", 4L));
        });
        AtomicInteger existsCall = new AtomicInteger();
        jdbc.onObject("FROM course_enrollments WHERE course_id=? AND student_id=? AND is_active=1",
                () -> existsCall.getAndIncrement() == 0 ? 0 : 1);
        Map<String, Object> partial = service.syncRoster(1L, map("adapter", "API", "rows", List.of(
                Map.of(), Map.of("studentNo", "S1"), Map.of("studentNo", "S2"), Map.of("studentNo", "S3"))), teacher);
        assertEquals("PARTIAL", partial.get("status"));
        assertEquals(2, partial.get("successRows"));
        assertEquals(2, partial.get("failedRows"));

        FakeJdbc jdbc2 = new FakeJdbc();
        jdbc2.onList("FROM users WHERE student_id=? AND role='STUDENT'", List.of(Map.of("id", 4L)))
                .onObject("FROM course_enrollments WHERE course_id=? AND student_id=? AND is_active=1", 1)
                .onMap("FROM integration_sync_jobs", map("id", 5L))
                .updateResult(0);
        PlatformBacklogService service2 = new PlatformBacklogService(jdbc2, access, new ObjectMapper(), collaboration);
        assertEquals("FAILED", service2.syncGrades(1L, Map.of("adapter", "FILE",
                "rows", List.of(Map.of("studentNo", "S1", "score", 80))), teacher).get("status"));
    }

    @Test
    void syncGradesCoversInvalidUsersScoresUpdateAndJobs() {
        assertThrows(BusinessException.class, () -> service.syncGrades(1L, Map.of("adapter", "BAD"), teacher));
        jdbc.onMap("FROM integration_sync_jobs", map("id", 1000L));
        jdbc.onList("FROM users WHERE student_id=? AND role='STUDENT'", List.of());
        assertEquals("SUCCEEDED", service.syncGrades(1L, Map.of("adapter", "file"), teacher).get("status"));
        jdbc.onList("FROM users WHERE student_id=? AND role='STUDENT'", List.of(Map.of("id", 4L)));
        assertEquals("PARTIAL", service.syncGrades(1L, map("adapter", "DB", "rows", List.of(
                Map.of("studentNo", "S1", "score", 80), Map.of("studentNo", "S2"))), teacher).get("status"));

        jdbc.onList("FROM users WHERE student_id=? AND role='STUDENT'", List.of(Map.of("id", 4L)));
        jdbc.updateResult(0);
        assertEquals("FAILED", service.syncGrades(1L, Map.of("adapter", "API",
                "rows", List.of(Map.of("studentNo", "S1", "score", 80))), teacher).get("status"));
        jdbc.updateResult(1);
        Map<String, Object> partial = service.syncGrades(1L, map("adapter", "API", "rows", List.of(
                Map.of("studentNo", "S1", "score", 80), Map.of("studentNo", "S2"))), teacher);
        assertEquals("PARTIAL", partial.get("status"));
        assertEquals(1, partial.get("successRows"));
        jdbc.onList("FROM integration_sync_jobs WHERE course_id=?", List.of(map("id", 1L)));
        assertEquals(1, service.syncJobs(1L, teacher).size());
    }

    @Test
    void tenantQuotaAndUpdatesCoverBounds() {
        assertThrows(BusinessException.class, () -> service.tenantQuota(1L));
        jdbc.onList("FROM tenants WHERE id=?", List.of(map("id", 1L, "max_courses", 10, "max_users", 100)));
        jdbc.onObject("FROM courses WHERE is_active=1", 5L);
        jdbc.onObject("FROM users WHERE deleted=0", 50L);
        assertEquals(true, service.tenantQuota(1L).get("withinQuota"));
        jdbc.onObject("FROM courses WHERE is_active=1", 100L);
        jdbc.onObject("FROM users WHERE deleted=0", 500L);
        assertEquals(false, service.tenantQuota(1L).get("withinQuota"));
        jdbc.onObject("FROM courses WHERE is_active=1", (Object) null);
        jdbc.onObject("FROM users WHERE deleted=0", 1L);
        assertNotNull(service.tenantQuota(1L));

        assertThrows(BusinessException.class, () -> service.updateTenantQuota(1L, Map.of("maxCourses", 0), teacher));
        assertThrows(BusinessException.class, () -> service.updateTenantQuota(1L, Map.of("maxUsers", 0), teacher));
        jdbc.onList("FROM tenants WHERE id=?", List.of(map("id", 1L, "max_courses", 10, "max_users", 10)));
        jdbc.onObject("FROM courses WHERE is_active=1", 5L);
        jdbc.onObject("FROM users WHERE deleted=0", 5L);
        assertNotNull(service.updateTenantQuota(1L, Map.of(), teacher));
        assertNotNull(service.updateTenantQuota(1L, Map.of("maxCourses", 20, "maxUsers", 20), teacher));
    }

    @Test
    void batchAdminOperationsCoverBranches() {
        assertThrows(BusinessException.class, () -> service.batchTransferTeachers(Map.of("items", List.of()), teacher));
        CourseHandoverRecord record = new CourseHandoverRecord();
        record.setId(55L);
        record.setFromTeacherId(9L);
        record.setToTeacherId(2L);
        record.setTransferredClasses(2);
        when(collaboration.handover(1L, 2L, "管理员跨教师批处理", 2L)).thenReturn(record);
        Map<String, Object> batch = service.batchTransferTeachers(Map.of("items", List.of(
                Map.of(), Map.of("courseId", 1L, "teacherId", 2L))), teacher);
        assertEquals(1L, batch.get("updated"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> results = (List<Map<String, Object>>) batch.get("results");
        assertEquals(true, results.get(1).get("updated"));
        assertEquals(9L, results.get(1).get("beforeTeacherId"));
        assertEquals(55L, results.get(1).get("recordId"));
        assertEquals(2, results.get(1).get("transferredClasses"));
        verify(collaboration).handover(1L, 2L, "管理员跨教师批处理", 2L);

        when(collaboration.handover(2L, 9L, "管理员跨教师批处理", 2L))
                .thenThrow(new BusinessException("只能指派本院教师为新负责人"));
        Map<String, Object> failed = service.batchTransferTeachers(Map.of(
                "items", List.of(Map.of("courseId", 2L, "teacherId", 9L))), teacher);
        assertEquals(0L, failed.get("updated"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> failedRows = (List<Map<String, Object>>) failed.get("results");
        assertEquals(false, failedRows.get(0).get("updated"));
        assertEquals("只能指派本院教师为新负责人", failedRows.get(0).get("reason"));

        assertThrows(BusinessException.class, () -> service.autoWithdrawRoster(Map.of(), teacher));
        jdbc.onList("FROM course_enrollments ce JOIN users u", List.of(map("id", 1L, "student_id", 4L)));
        assertEquals(1, service.autoWithdrawRoster(Map.of("courseId", 1L), teacher).get("withdrawn"));
        jdbc.onList("FROM course_enrollments ce JOIN users u", List.of());
        assertEquals(0, service.autoWithdrawRoster(Map.of("courseId", 1L), teacher).get("withdrawn"));

        assertThrows(BusinessException.class, () -> service.recycleDefinitions(Map.of(), teacher));
        AtomicInteger refs = new AtomicInteger();
        jdbc.onObject("FROM courses WHERE definition_id=?", () -> switch (refs.getAndIncrement()) {
            case 0 -> 2;
            case 1 -> 0;
            default -> null;
        });
        jdbc.updateResult(1);
        Map<String, Object> rec = service.recycleDefinitions(Map.of("definitionIds", List.of(1L, 2L, 3L)), teacher);
        assertEquals(2L, rec.get("recycled"));
        refs.set(0);
        jdbc.updateResult(0);
        Map<String, Object> none = service.recycleDefinitions(Map.of("definitionIds", List.of(2L)), teacher);
        assertEquals(0L, none.get("recycled"));
    }

    @Test
    void campusDashboardCoversCacheRefreshAndCollegeFiltering() {
        jdbc.onList("FROM courses c LEFT JOIN colleges", List.of(
                map("course_id", 1L, "name", "课1", "college_id", 1L, "students", 10, "weekActivities", 3, "avgScore", 80),
                map("course_id", 2L, "name", "课2", "college_id", null, "students", 5, "weekActivities", 1, "avgScore", 70),
                map("course_id", 3L, "name", "课3", "college_id", 9L, "students", 2, "weekActivities", 0, "avgScore", 50)))
                .onList("FROM colleges ORDER BY id", List.of(map("id", 1L, "name", "计算机学院")))
                .onObject("FROM ai_call_logs", 7L);
        Map<String, Object> first = service.campusDashboard(false);
        assertEquals(3, first.get("courseCount"));
        assertEquals(17L, first.get("studentEnrollments"));
        assertEquals(7L, first.get("aiCalls24h"));
        Map<String, Object> cached = service.campusDashboard(false);
        assertEquals(first.get("generatedAt"), cached.get("generatedAt"));
        jdbc.onObject("FROM ai_call_logs", (Object) null);
        Map<String, Object> refreshed = service.campusDashboard(true);
        assertEquals(0L, refreshed.get("aiCalls24h"));
        assertNotNull(refreshed.get("colleges"));
    }
}