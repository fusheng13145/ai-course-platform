package com.aicourse.extension.application;

import com.aicourse.course.domain.CourseCollaborationService;
import com.aicourse.course.model.CourseHandoverRecord;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;

@Service
public class PlatformBacklogService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(PlatformBacklogService.class);

    private final JdbcTemplate jdbc;
    private final CourseAccessControl access;
    private final ObjectMapper mapper;
    private final CourseCollaborationService collaboration;
    private final Map<String, Object[]> dashboardCache = new ConcurrentHashMap<>();

    public PlatformBacklogService(JdbcTemplate jdbc, CourseAccessControl access, ObjectMapper mapper,
                                  CourseCollaborationService collaboration) {
        this.jdbc = jdbc;
        this.access = access;
        this.mapper = mapper;
        this.collaboration = collaboration;
    }

    // ===================== L3-02 课程门户 =====================

    public List<Map<String, Object>> catalog(String keyword, String category, String difficulty) {
        StringBuilder sql = new StringBuilder(
                "SELECT d.id definition_id,d.code,d.name,d.description,d.credits,d.hours,d.category,d.difficulty,d.tags,d.cover_image," +
                "d.syllabus_url,d.visibility,d.college_id,COALESCE(c.name,d.name) college_name," +
                "(SELECT COUNT(*) FROM courses x WHERE x.definition_id=d.id AND x.is_active=1 AND x.status='ACTIVE') active_courses " +
                "FROM course_definitions d LEFT JOIN colleges c ON c.id=d.college_id WHERE d.status<>'DISABLED' AND d.visibility<>'PRIVATE'");
        List<Object> args = new ArrayList<>();
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (d.name LIKE ? OR d.description LIKE ? OR d.tags LIKE ?)");
            String like = "%" + keyword.trim() + "%";
            args.add(like); args.add(like); args.add(like);
        }
        if (category != null && !category.isBlank()) { sql.append(" AND d.category=?"); args.add(category); }
        if (difficulty != null && !difficulty.isBlank()) { sql.append(" AND d.difficulty=?"); args.add(difficulty); }
        sql.append(" ORDER BY d.id DESC LIMIT 100");
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    public Map<String, Object> catalogDetail(Long definitionId) {
        Map<String, Object> def = jdbc.queryForList(
                "SELECT d.*, c.name college_name FROM course_definitions d LEFT JOIN colleges c ON c.id=d.college_id WHERE d.id=?", definitionId)
                .stream().findFirst().orElseThrow(() -> new BusinessException(ApiCode.NOT_FOUND, "课程定义不存在"));
        def.put("courses", jdbc.queryForList(
                "SELECT id,code,name,semester,max_students,teacher_id,enrollment_type FROM courses WHERE definition_id=? AND is_active=1 AND status='ACTIVE'", definitionId));
        return def;
    }

    @Transactional
    public Map<String, Object> applyJoin(Long courseId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> course = jdbc.queryForList("SELECT id FROM courses WHERE id=?", courseId).stream().findFirst().orElse(null);
        Long targetCourse = courseId;
        if (course == null) {
            List<Map<String, Object>> byDef = jdbc.queryForList("SELECT id FROM courses WHERE definition_id=? AND is_active=1 AND status='ACTIVE' ORDER BY id LIMIT 1", courseId);
            if (byDef.isEmpty()) throw new BusinessException("课程不存在");
            targetCourse = ((Number) byDef.get(0).get("id")).longValue();
        }
        Long sid = (Long) auth.getPrincipal();
        Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM course_join_applications WHERE course_id=? AND student_id=? AND status='PENDING'", Integer.class, targetCourse, sid);
        if (exists != null && exists > 0) throw new BusinessException("已有待审核申请");
        Integer enrolled = jdbc.queryForObject("SELECT COUNT(*) FROM course_enrollments WHERE course_id=? AND student_id=? AND is_active=1", Integer.class, targetCourse, sid);
        if (enrolled != null && enrolled > 0) throw new BusinessException("已加入该课程");
        jdbc.update("INSERT INTO course_join_applications(course_id,student_id,reason) VALUES(?,?,?)", targetCourse, sid, str(body.get("reason")));
        return jdbc.queryForMap("SELECT * FROM course_join_applications WHERE id=LAST_INSERT_ID()");
    }

    public List<Map<String, Object>> myApplications(Authentication auth) {
        return jdbc.queryForList("SELECT * FROM course_join_applications WHERE student_id=? ORDER BY id DESC", auth.getPrincipal());
    }

    public List<Map<String, Object>> courseApplications(Long courseId, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        return jdbc.queryForList("SELECT a.*,u.full_name FROM course_join_applications a LEFT JOIN users u ON u.id=a.student_id WHERE a.course_id=? ORDER BY a.id DESC", courseId);
    }

    @Transactional
    public Map<String, Object> reviewApplication(Long appId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> app = jdbc.queryForList("SELECT * FROM course_join_applications WHERE id=?", appId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("申请不存在"));
        access.assertCanManageCourse(((Number) app.get("course_id")).longValue(), auth);
        String status = str(body.get("status")).toUpperCase();
        if (!List.of("APPROVED", "REJECTED").contains(status)) throw new BusinessException("status 只能是 APPROVED/REJECTED");
        jdbc.update("UPDATE course_join_applications SET status=?, reviewer_id=?, review_note=?, reviewed_at=NOW() WHERE id=?",
                status, auth.getPrincipal(), str(body.get("note")), appId);
        if ("APPROVED".equals(status)) {
            Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM course_enrollments WHERE course_id=? AND student_id=? AND is_active=1", Integer.class,
                    app.get("course_id"), app.get("student_id"));
            if (count == null || count == 0) {
                java.util.List<Long> classIds = jdbc.queryForList(
                        "SELECT id FROM teaching_classes WHERE course_id=? ORDER BY id LIMIT 1", Long.class, app.get("course_id"));
                if (classIds.isEmpty()) throw new BusinessException("课程尚未配置教学班，无法通过入课申请");
                jdbc.update("INSERT INTO course_enrollments(student_id,course_id,teaching_class_id,approval_status,approval_time,approved_by,is_active,source,enrolled_at,created_at,updated_at) " +
                                "VALUES(?,?,?,'APPROVED',NOW(),?,1,'APPLICATION',NOW(),NOW(),NOW())",
                        app.get("student_id"), app.get("course_id"), classIds.get(0), auth.getPrincipal());
            }
        }
        return jdbc.queryForMap("SELECT * FROM course_join_applications WHERE id=?", appId);
    }

    // ===================== L3-03 Web Push 订阅登记 =====================

    public Map<String, Object> subscribePush(Map<String, Object> body, Authentication auth) {
        String endpoint = str(body.get("endpoint"));
        if (endpoint.isBlank()) throw new BusinessException("endpoint 不能为空");
        List<String> categories = body.get("categories") instanceof List<?> l ? l.stream().map(String::valueOf).toList()
                : List.of("HOMEWORK_DUE", "GRADE_PUBLISHED", "ANNOUNCEMENT", "CLASSROOM_ACTIVITY");
        jdbc.update("INSERT INTO push_subscriptions(user_id,endpoint,p256dh,auth_secret,categories,enabled) VALUES(?,?,?,?,?,1) " +
                        "ON DUPLICATE KEY UPDATE user_id=VALUES(user_id), p256dh=VALUES(p256dh), auth_secret=VALUES(auth_secret), categories=VALUES(categories), enabled=1",
                auth.getPrincipal(), endpoint, str(body.get("keys") != null ? castMap(body.get("keys")).get("p256dh") : body.get("p256dh")),
                str(body.get("keys") != null ? castMap(body.get("keys")).get("auth") : body.get("auth")), json(categories));
        Map<String, Object> row = jdbc.queryForMap("SELECT id,user_id,endpoint,categories,enabled,created_at FROM push_subscriptions WHERE endpoint=?", endpoint);
        row.put("registrationOnly", true);
        return row;
    }

    public Map<String, Object> unsubscribePush(Map<String, Object> body, Authentication auth) {
        int updated = jdbc.update("UPDATE push_subscriptions SET enabled=0 WHERE endpoint=? AND user_id=?", str(body.get("endpoint")), auth.getPrincipal());
        return Map.of("disabled", updated);
    }

    public List<Map<String, Object>> myPushSubscriptions(Authentication auth) {
        return jdbc.queryForList("SELECT id,endpoint,categories,enabled,created_at FROM push_subscriptions WHERE user_id=? ORDER BY id DESC", auth.getPrincipal());
    }

    public Map<String, Object> pushStatus(Authentication auth) {
        long total = count("SELECT COUNT(*) FROM push_subscriptions WHERE enabled=1");
        long mine = count("SELECT COUNT(*) FROM push_subscriptions WHERE enabled=1 AND user_id=?", auth.getPrincipal());
        return Map.of("enabledSubscriptions", total, "mine", mine, "webPushSender", "NOT_CONNECTED",
                "note", "仅完成订阅登记与分类偏好；实际 Web Push 加密投递需部署 VAPID 发送端");
    }

    // ===================== L3-04 分组自选/组长/互评权重/附件 =====================

    @Transactional
    public Map<String, Object> configureGroup(Long groupId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> g = jdbc.queryForList("SELECT course_id FROM course_groups WHERE id=?", groupId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("分组不存在"));
        access.assertCanManageCourse(((Number) g.get("course_id")).longValue(), auth);
        Long leaderId = num(body.get("leaderId"));
        Long tcId = num(body.get("teachingClassId"));
        Integer max = body.get("maxMembers") == null ? null : ((Number) body.get("maxMembers")).intValue();
        if (leaderId != null && !exists("SELECT COUNT(*) FROM course_group_members WHERE group_id=? AND student_id=?", groupId, leaderId)) {
            throw new BusinessException("组长须为组内成员");
        }
        jdbc.update("UPDATE course_groups SET leader_id=?, teaching_class_id=?, max_members=? WHERE id=?", leaderId, tcId, max, groupId);
        return jdbc.queryForMap("SELECT * FROM course_groups WHERE id=?", groupId);
    }

    @Transactional
    public Map<String, Object> selfJoinGroup(Long groupId, Authentication auth) {
        Map<String, Object> g = jdbc.queryForList("SELECT * FROM course_groups WHERE id=?", groupId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("分组不存在"));
        Long sid = (Long) auth.getPrincipal();
        Long courseId = ((Number) g.get("course_id")).longValue();
        Integer already = jdbc.queryForObject(
                "SELECT COUNT(*) FROM course_group_members m JOIN course_groups g2 ON g2.id=m.group_id WHERE m.course_id=? AND m.student_id=?", Integer.class, courseId, sid);
        if (already != null && already > 0) throw new BusinessException("一人只能加入一个分组");
        if (g.get("max_members") != null) {
            Integer size = jdbc.queryForObject("SELECT COUNT(*) FROM course_group_members WHERE group_id=?", Integer.class, groupId);
            if (size != null && size >= ((Number) g.get("max_members")).intValue()) throw new BusinessException("分组已满员");
        }
        jdbc.update("INSERT INTO course_group_members(group_id,course_id,student_id) VALUES(?,?,?)", groupId, courseId, sid);
        return jdbc.queryForMap("SELECT * FROM course_groups WHERE id=?", groupId);
    }

    public Map<String, Object> savePeerWeights(Long taskId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> task = jdbc.queryForList("SELECT course_id FROM tasks WHERE id=?", taskId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("作业不存在"));
        access.assertCanManageCourse(((Number) task.get("course_id")).longValue(), auth);
        double self = dbl(body.get("selfWeight"), 0), peer = dbl(body.get("peerWeight"), 10), group = dbl(body.get("groupWeight"), 0),
                inter = dbl(body.get("intergroupWeight"), 0), teacher = dbl(body.get("teacherWeight"), 90);
        double total = self + peer + group + inter + teacher;
        if (Math.abs(total - 100) > 0.01 || teacher < 0 || self < 0 || peer < 0 || group < 0 || inter < 0) {
            throw new BusinessException("四类评价与教师权重合计必须为 100%");
        }
        jdbc.update("INSERT INTO peer_review_configs(task_id,enabled,self_weight,peer_weight,group_weight,intergroup_weight,teacher_weight,reviewer_count,anonymous) " +
                        "VALUES(?,1,?,?,?,?,?,2,1) ON DUPLICATE KEY UPDATE self_weight=VALUES(self_weight),peer_weight=VALUES(peer_weight),group_weight=VALUES(group_weight),intergroup_weight=VALUES(intergroup_weight),teacher_weight=VALUES(teacher_weight)",
                taskId, self, peer, group, inter, teacher);
        return jdbc.queryForMap("SELECT * FROM peer_review_configs WHERE task_id=?", taskId);
    }

    @Transactional
    public Map<String, Object> submitGroupAttachment(Long taskId, Long groupId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> task = jdbc.queryForList("SELECT course_id FROM tasks WHERE id=?", taskId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("作业不存在"));
        Long sid = (Long) auth.getPrincipal();
        Integer member = jdbc.queryForObject("SELECT COUNT(*) FROM course_group_members WHERE group_id=? AND student_id=?", Integer.class, groupId, sid);
        if (member == null || member == 0) throw new BusinessException(ApiCode.FORBIDDEN, "非本组成员");
        List<?> urls = body.get("attachmentUrls") instanceof List<?> l ? l : List.of();
        jdbc.update("INSERT INTO group_task_submissions(task_id,course_id,group_id,content,attachment_urls,status,submitted_by,submitted_at,created_at,updated_at) " +
                        "VALUES(?,?,?,?,?,'SUBMITTED',?,NOW(),NOW(),NOW()) ON DUPLICATE KEY UPDATE content=VALUES(content), attachment_urls=VALUES(attachment_urls), updated_at=NOW()",
                taskId, task.get("course_id"), groupId, str(body.get("content")), json(urls), sid);
        return jdbc.queryForMap("SELECT * FROM group_task_submissions WHERE task_id=? AND group_id=?", taskId, groupId);
    }

    // ===================== L3-05 QTI / LTI / SCORM 契约 =====================

    public Map<String, Object> exportQti(Long examPaperId, Authentication auth) {
        Map<String, Object> paper = jdbc.queryForList("SELECT course_id,title FROM exam_papers WHERE id=?", examPaperId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("试卷不存在"));
        access.assertCanManageCourse(((Number) paper.get("course_id")).longValue(), auth);
        List<Map<String, Object>> questions = jdbc.queryForList(
                "SELECT q.id,q.type,q.content,q.options,q.correct_answers FROM exam_questions eq JOIN questions q ON q.id=eq.question_id WHERE eq.exam_paper_id=? ORDER BY eq.order_index", examPaperId);
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><assessmentTest xmlns=\"http://www.imsglobal.org/xsd/imsqtiasi_v2p1\" identifier=\"paper-")
                .append(examPaperId).append("\" title=\"").append(escapeXml(str(paper.get("title")))).append("\">");
        for (Map<String, Object> q : questions) {
            xml.append("<assessmentItem identifier=\"q-").append(q.get("id")).append("\" title=\"question\" adaptive=\"false\">")
                    .append("<itemBody><choiceInteraction responseIdentifier=\"RESPONSE\" maxChoices=\"1\"><prompt>")
                    .append(escapeXml(str(q.get("content")))).append("</prompt>");
            for (String opt : parseOptions(q.get("options"))) {
                xml.append("<simpleChoice identifier=\"").append(escapeXml(opt)).append("\">").append(escapeXml(opt)).append("</simpleChoice>");
            }
            xml.append("</choiceInteraction></itemBody><responseDeclaration identifier=\"RESPONSE\" cardinality=\"single\" baseType=\"identifier\"><correctResponse><value>")
                    .append(escapeXml(firstToken(q.get("correct_answers")))).append("</value></correctResponse></responseDeclaration></assessmentItem>");
        }
        xml.append("</assessmentTest>");
        return Map.of("fileName", "qti-paper-" + examPaperId + ".xml", "contentType", "application/xml",
                "xml", xml.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Transactional
    public Map<String, Object> importQti(Long courseId, String xml, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        List<Map<String, Object>> parsed = new ArrayList<>();
        try {
            var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            var items = doc.getElementsByTagName("assessmentItem");
            for (int i = 0; i < items.getLength(); i++) {
                var item = (org.w3c.dom.Element) items.item(i);
                String prompt = textOf(item, "prompt");
                String correct = textOf(item, "value");
                if (prompt.isBlank()) continue;
                List<String> opts = new ArrayList<>();
                var choices = item.getElementsByTagName("simpleChoice");
                for (int j = 0; j < choices.getLength(); j++) opts.add(choices.item(j).getTextContent());
                jdbc.update("INSERT INTO questions(course_id,type,content,options,correct_answers,difficulty,score,knowledge_points,explanation,created_by,is_active,review_status,created_at,updated_at) " +
                                "VALUES(?,'SINGLE_CHOICE',?,?,?,'MEDIUM',1,'[]','QTI 导入',?,1,'DRAFT',NOW(),NOW())",
                        courseId, prompt, json(opts), json(List.of(correct.isEmpty() ? "A" : correct)), auth.getPrincipal());
                parsed.add(Map.of("content", prompt, "options", opts, "correct", correct));
            }
        } catch (Exception e) {
            throw new BusinessException("QTI 解析失败: " + e.getMessage());
        }
        return Map.of("imported", parsed.size(), "items", parsed);
    }

    public Map<String, Object> ltiDeepLinking(Long courseId, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        return Map.of("issuer", "aicourse-platform", "audience", "lti-platform", "deploymentId", "default",
                "courseId", courseId, "deepLinking", true, "agsScoreReturn", true,
                "note", "LTI 1.3 契约响应；未与真实 LMS 对接，不宣称已完成联调");
    }

    public Map<String, Object> ltiScoreReturn(Long courseId, Map<String, Object> body, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        jdbc.update("INSERT INTO lti_score_returns(course_id,student_id,score,max_score,status,payload) VALUES(?,?,?,?,'QUEUED',?)",
                courseId, num(body.get("studentId")), body.get("score"), body.get("maxScore"), json(body));
        return Map.of("status", "QUEUED", "delivered", false);
    }

    public Map<String, Object> scormImport(Long courseId, Map<String, Object> body, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        Object items = body.get("items");
        int imported = 0;
        if (items instanceof List<?> list) {
            for (Object o : list) {
                Map<String, Object> it = castMap(o);
                if (str(it.get("identifier")).isBlank()) continue;
                jdbc.update("INSERT INTO task_completions(student_id,task_id,course_id,task_type,completed,completed_at,created_at,updated_at) " +
                                "SELECT ?,0,?,'SCORM',1,NOW(),NOW(),NOW() WHERE NOT EXISTS (SELECT 1 FROM task_completions WHERE student_id=? AND course_id=? AND task_type='SCORM' AND task_id=0)",
                        auth.getPrincipal(), courseId, auth.getPrincipal(), courseId);
                imported++;
            }
        }
        return Map.of("courseId", courseId, "items", imported, "scormVersionContract", "1.2", "tracking", "TASK_COMPLETIONS_READY");
    }

    // ===================== L3-06 教务系统对接 =====================

    @Transactional
    public Map<String, Object> syncRoster(Long courseId, Map<String, Object> body, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        String adapter = str(body.get("adapter")).toUpperCase();
        if (!List.of("FILE", "DB", "API").contains(adapter)) throw new BusinessException("adapter 只能是 FILE/DB/API");
        List<Map<String, Object>> rows = body.get("rows") instanceof List<?> l ? l.stream().map(this::castMap).toList() : List.of();
        List<String> errors = new ArrayList<>();
        int success = 0;
        for (Map<String, Object> r : rows) {
            String studentNo = str(r.get("studentNo"));
            if (studentNo.isBlank()) { errors.add("缺少 studentNo"); continue; }
            List<Map<String, Object>> users = jdbc.queryForList("SELECT id FROM users WHERE student_id=? AND role='STUDENT'", studentNo);
            if (users.isEmpty()) { errors.add("查无学生 " + studentNo); continue; }
            Long sid = ((Number) users.get(0).get("id")).longValue();
            Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM course_enrollments WHERE course_id=? AND student_id=? AND is_active=1", Integer.class, courseId, sid);
            if (exists == null || exists == 0) {
                jdbc.update("INSERT INTO course_enrollments(student_id,course_id,approval_status,approval_time,approved_by,is_active,source,enrolled_at,created_at,updated_at) " +
                                "VALUES(?,?,'APPROVED',NOW(),?,1,'SYNC',NOW(),NOW(),NOW())",
                        sid, courseId, auth.getPrincipal());
            }
            success++;
        }
        Long jobId = insertSyncJob(adapter, "ROSTER", courseId, rows.size(), success, errors, body, auth);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("jobId", jobId); out.put("status", errors.isEmpty() ? "SUCCEEDED" : success > 0 ? "PARTIAL" : "FAILED");
        out.put("totalRows", rows.size()); out.put("successRows", success); out.put("failedRows", errors.size());
        out.put("reconciliation", Map.of("expected", rows.size(), "actual", success + errors.size(), "balancing", errors.size()));
        out.put("errors", errors);
        return out;
    }

    @Transactional
    public Map<String, Object> syncGrades(Long courseId, Map<String, Object> body, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        String adapter = str(body.get("adapter")).toUpperCase();
        if (!List.of("FILE", "DB", "API").contains(adapter)) throw new BusinessException("adapter 只能是 FILE/DB/API");
        List<Map<String, Object>> rows = body.get("rows") instanceof List<?> l ? l.stream().map(this::castMap).toList() : List.of();
        List<String> errors = new ArrayList<>();
        int success = 0;
        for (Map<String, Object> r : rows) {
            String studentNo = str(r.get("studentNo"));
            List<Map<String, Object>> users = jdbc.queryForList("SELECT id FROM users WHERE student_id=? AND role='STUDENT'", studentNo);
            if (users.isEmpty() || r.get("score") == null) { errors.add("无效学生或成绩: " + studentNo); continue; }
            Long sid = ((Number) users.get(0).get("id")).longValue();
            int updated = jdbc.update("UPDATE course_enrollments SET final_score=?, updated_at=NOW() WHERE course_id=? AND student_id=? AND is_active=1",
                    r.get("score"), courseId, sid);
            if (updated == 0) { errors.add("学生未选课: " + studentNo); continue; }
            success++;
        }
        Long jobId = insertSyncJob(adapter, "GRADES", courseId, rows.size(), success, errors, body, auth);
        return Map.of("jobId", jobId, "status", errors.isEmpty() ? "SUCCEEDED" : success > 0 ? "PARTIAL" : "FAILED",
                "totalRows", rows.size(), "successRows", success, "failedRows", errors.size(), "errors", errors);
    }

    public List<Map<String, Object>> syncJobs(Long courseId, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        return jdbc.queryForList("SELECT * FROM integration_sync_jobs WHERE course_id=? ORDER BY id DESC LIMIT 50", courseId);
    }

    private Long insertSyncJob(String adapter, String jobType, Long courseId, int total, int success, List<String> errors, Map<String, Object> body, Authentication auth) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO integration_sync_jobs(adapter_type,job_type,course_id,status,total_rows,success_rows,failed_rows,errors,payload,created_by,finished_at) " +
                    "VALUES(?,?,?,?,?,?,?,?,?,?,NOW())", Statement.RETURN_GENERATED_KEYS);
            try {
                ps.setString(1, adapter); ps.setString(2, jobType); ps.setLong(3, courseId);
                ps.setString(4, errors.isEmpty() ? "SUCCEEDED" : success > 0 ? "PARTIAL" : "FAILED");
                ps.setInt(5, total); ps.setInt(6, success); ps.setInt(7, errors.size());
                ps.setString(8, json(errors)); ps.setString(9, json(body)); ps.setLong(10, (Long) auth.getPrincipal());
                return ps;
            } catch (SQLException e) {
                ps.close();
                throw e;
            }
        }, kh);
        return kh.getKey().longValue();
    }

    // ===================== L3-07 多租户扩展点 =====================

    public Map<String, Object> tenantQuota(Long tenantId) {
        Map<String, Object> t = jdbc.queryForList("SELECT * FROM tenants WHERE id=?", tenantId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("租户不存在"));
        long courses = count("SELECT COUNT(*) FROM courses WHERE is_active=1");
        long users = count("SELECT COUNT(*) FROM users WHERE deleted=0");
        t.put("currentCourses", courses); t.put("currentUsers", users);
        t.put("withinQuota", courses <= ((Number) t.get("max_courses")).longValue() && users <= ((Number) t.get("max_users")).longValue());
        return t;
    }

    public Map<String, Object> updateTenantQuota(Long tenantId, Map<String, Object> body, Authentication auth) {
        Integer maxCourses = body.get("maxCourses") == null ? null : ((Number) body.get("maxCourses")).intValue();
        Integer maxUsers = body.get("maxUsers") == null ? null : ((Number) body.get("maxUsers")).intValue();
        if ((maxCourses != null && maxCourses < 1) || (maxUsers != null && maxUsers < 1)) throw new BusinessException("配额必须为正数");
        jdbc.update("UPDATE tenants SET max_courses=COALESCE(?,max_courses), max_users=COALESCE(?,max_users) WHERE id=?", maxCourses, maxUsers, tenantId);
        return tenantQuota(tenantId);
    }

    // ===================== 5A SC-06 管理员批处理残余 =====================

    /**
     * 跨教师批处理：逐门课复用 {@link CourseCollaborationService#handover}，
     * 同事务把课程负责人与教学班主讲一起转走、清理目标人的协作者冗余行、落移交流水和缓存失效；
     * 任一门课校验失败只记该行失败，不拖垮同批其他课程。
     */
    public Map<String, Object> batchTransferTeachers(Map<String, Object> body, Authentication auth) {
        List<Map<String, Object>> items = body.get("items") instanceof List<?> l ? l.stream().map(this::castMap).toList() : List.of();
        if (items.isEmpty()) throw new BusinessException("items 不能为空");
        Long operatorId = auth != null && auth.getPrincipal() instanceof Number n ? n.longValue() : null;
        List<Map<String, Object>> results = new ArrayList<>();
        for (Map<String, Object> it : items) {
            Long courseId = num(it.get("courseId")), teacherId = num(it.get("teacherId"));
            if (courseId == null || teacherId == null) {
                results.add(Map.of("courseId", String.valueOf(courseId), "updated", false, "reason", "缺少 courseId/teacherId"));
                continue;
            }
            try {
                CourseHandoverRecord record = collaboration.handover(
                        courseId, teacherId, "管理员跨教师批处理", operatorId);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("courseId", courseId);
                row.put("updated", true);
                Long fromTeacherId = record.getFromTeacherId();
                row.put("beforeTeacherId", fromTeacherId == null ? Long.valueOf(0L) : fromTeacherId);
                row.put("teacherId", teacherId);
                row.put("recordId", record.getId());
                row.put("transferredClasses", record.getTransferredClasses());
                results.add(row);
            } catch (BusinessException e) {
                log.debug("批量移交课程失败 courseId={} teacherId={}", courseId, teacherId, e);
                results.add(Map.of("courseId", courseId, "updated", false, "reason", e.getMessage()));
            }
        }
        return Map.of("requested", items.size(), "updated", results.stream().filter(r -> Boolean.TRUE.equals(r.get("updated"))).count(), "results", results);
    }

    @Transactional
    public Map<String, Object> autoWithdrawRoster(Map<String, Object> body, Authentication auth) {
        Long courseId = num(body.get("courseId"));
        if (courseId == null) throw new BusinessException("courseId 不能为空");
        List<Map<String, Object>> stale = jdbc.queryForList(
                "SELECT ce.id, ce.student_id, ce.source_admin_class_id, u.admin_class_id current_admin_class_id " +
                "FROM course_enrollments ce JOIN users u ON u.id=ce.student_id " +
                "WHERE ce.course_id=? AND ce.is_active=1 AND ce.source_admin_class_id IS NOT NULL " +
                "AND (u.admin_class_id IS NULL OR u.admin_class_id<>ce.source_admin_class_id)", courseId);
        for (Map<String, Object> e : stale) {
            jdbc.update("UPDATE course_enrollments SET approval_status='CANCELLED', is_active=0, approval_comment=?, updated_at=NOW() WHERE id=?",
                    "行政班名单变更自动退选", e.get("id"));
        }
        jdbc.update("INSERT INTO operation_logs(user_id,username,module,action,target,target_id,created_at) VALUES(?,?,'ENROLLMENT','AUTO_WITHDRAW_ROSTER','COURSE',?,NOW())",
                auth.getPrincipal(), str(auth.getName()), courseId);
        return Map.of("courseId", courseId, "withdrawn", stale.size(), "enrollmentIds", stale.stream().map(e -> e.get("id")).toList());
    }

    @Transactional
    public Map<String, Object> recycleDefinitions(Map<String, Object> body, Authentication auth) {
        List<Long> ids = body.get("definitionIds") instanceof List<?> l ? l.stream().map(o -> ((Number) o).longValue()).toList() : List.of();
        if (ids.isEmpty()) throw new BusinessException("definitionIds 不能为空");
        List<Map<String, Object>> results = new ArrayList<>();
        for (Long id : ids) {
            Integer refs = jdbc.queryForObject("SELECT COUNT(*) FROM courses WHERE definition_id=?", Integer.class, id);
            if (refs != null && refs > 0) {
                results.add(Map.of("definitionId", id, "recycled", false, "reason", "仍被 " + refs + " 个课程实例引用"));
                continue;
            }
            int deleted = jdbc.update("DELETE FROM course_definitions WHERE id=?", id);
            results.add(Map.of("definitionId", id, "recycled", deleted > 0));
        }
        return Map.of("requested", ids.size(), "recycled", results.stream().filter(r -> Boolean.TRUE.equals(r.get("recycled"))).count(), "results", results);
    }

    // ===================== L3-09 数据大屏 =====================

    public Map<String, Object> campusDashboard(boolean refresh) {
        long now = System.currentTimeMillis();
        Object[] cached = dashboardCache.get("campus");
        if (!refresh && cached != null && now - (Long) cached[0] < 5 * 60 * 1000L) return castMap(cached[1]);
        List<Map<String, Object>> courseRows = jdbc.queryForList(
                "SELECT c.id course_id,c.name,c.college_id,COALESCE(col.name,'未归属') college_name," +
                "(SELECT COUNT(*) FROM course_enrollments ce WHERE ce.course_id=c.id AND ce.is_active=1 AND ce.approval_status='APPROVED') students," +
                "(SELECT COUNT(*) FROM learning_records lr WHERE lr.course_id=c.id AND lr.created_at>=DATE_SUB(NOW(),INTERVAL 7 DAY)) weekActivities," +
                "(SELECT AVG(final_score) FROM course_enrollments ce WHERE ce.course_id=c.id AND ce.is_active=1) avgScore " +
                "FROM courses c LEFT JOIN colleges col ON col.id=c.college_id WHERE c.is_active=1 AND c.status='ACTIVE' ORDER BY c.id");
        List<Map<String, Object>> colleges = jdbc.queryForList("SELECT id,name FROM colleges ORDER BY id");
        List<Map<String, Object>> overview = new ArrayList<>();
        for (Map<String, Object> col : colleges) {
            long cid = ((Number) col.get("id")).longValue();
            List<Map<String, Object>> cs = courseRows.stream().filter(c -> c.get("college_id") != null && ((Number) c.get("college_id")).longValue() == cid).toList();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("collegeId", cid); row.put("collegeName", col.get("name")); row.put("courseCount", cs.size());
            row.put("studentCount", cs.stream().mapToLong(c -> ((Number) c.get("students")).longValue()).sum());
            row.put("weekActivityCount", cs.stream().mapToLong(c -> ((Number) c.get("weekActivities")).longValue()).sum());
            row.put("courses", cs);
            overview.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("generatedAt", java.time.LocalDateTime.now().toString());
        out.put("cacheTtlSeconds", 300);
        out.put("colleges", overview);
        out.put("courseCount", courseRows.size());
        out.put("studentEnrollments", courseRows.stream().mapToLong(c -> ((Number) c.get("students")).longValue()).sum());
        out.put("aiCalls24h", count("SELECT COUNT(*) FROM ai_call_logs WHERE created_at>=DATE_SUB(NOW(),INTERVAL 1 DAY)"));
        dashboardCache.put("campus", new Object[]{now, out});
        return out;
    }

    // ===================== helpers =====================

    private String textOf(org.w3c.dom.Element item, String tag) {
        var nodes = item.getElementsByTagName(tag);
        return nodes.getLength() == 0 ? "" : nodes.item(0).getTextContent();
    }
    private String firstToken(Object value) {
        String s = str(value).replace("[", "").replace("]", "").replace("\"", "").trim();
        return s.contains(",") ? s.substring(0, s.indexOf(',')).trim() : s;
    }
    private List<String> parseOptions(Object options) {
        if (options == null) return List.of();
        String s = String.valueOf(options).trim();
        List<String> out = new ArrayList<>();
        try {
            if (s.startsWith("[")) {
                for (Object o : mapper.readValue(s, List.class)) {
                    if (o instanceof Map<?, ?> m) {
                        Object c = m.containsKey("label") ? m.get("label") : m.containsKey("content") ? m.get("content") : m.get("text");
                        if (c != null) out.add(String.valueOf(c));
                    } else if (o != null) out.add(String.valueOf(o));
                }
                return out;
            }
        } catch (Exception e) { log.debug("解析失败，使用回退路径", e); }
        for (String p : s.split("[,;\\n]")) if (!p.isBlank()) out.add(p.trim());
        return out;
    }
    private String escapeXml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object o) { return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of(); }
    private String json(Object v) { try { return mapper.writeValueAsString(v); } catch (Exception e) { log.debug("JSON 序列化失败", e); return "[]"; } }
    private String str(Object o) { return o == null ? "" : String.valueOf(o); }
    private Long num(Object o) { return o == null ? null : ((Number) o).longValue(); }
    private double dbl(Object o, double def) { return o == null ? def : ((Number) o).doubleValue(); }
    private boolean exists(String sql, Object... args) { return count(sql, args) > 0; }
    private long count(String sql, Object... args) { Long n = jdbc.queryForObject(sql, Long.class, args); return n == null ? 0 : n; }
}