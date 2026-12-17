package com.aicourse.extension.application;

import com.aicourse.assessment.domain.GradeService;
import com.aicourse.assessment.model.FinalGradeVO;
import com.aicourse.assessment.model.GradeComponentDetailVO;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class GradeBacklogService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(GradeBacklogService.class);

    private final JdbcTemplate jdbc;
    private final GradeService gradeService;
    private final CourseAccessControl access;
    private final ObjectMapper mapper;

    public GradeBacklogService(JdbcTemplate jdbc, GradeService gradeService,
                               CourseAccessControl access, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.gradeService = gradeService;
        this.access = access;
        this.mapper = mapper;
    }

    private void requireManage(Long courseId, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
    }

    @Transactional
    public Map<String, Object> publishGrades(Long courseId, Integer freezeDays, Authentication auth) {
        requireManage(courseId, auth);
        Map<String, Object> policy = jdbc.queryForList(
                "SELECT id FROM grade_policies WHERE course_id=? ORDER BY is_default DESC, id DESC LIMIT 1",
                courseId).stream().findFirst().orElseThrow(() -> new BusinessException("课程尚未配置成绩方案"));
        Long policyId = ((Number) policy.get("id")).longValue();
        // 公示快照必须复用 GradeService 的加权总评口径，不能直接把各维度原始分求和。
        List<FinalGradeVO> report = gradeService.courseReport(courseId);
        Map<Long, Long> classByStudent = new LinkedHashMap<>();
        jdbc.queryForList("SELECT student_id, teaching_class_id FROM course_enrollments WHERE course_id=? ORDER BY id DESC", courseId)
                .forEach(r -> {
                    Long sid = ((Number) r.get("student_id")).longValue();
                    Long tc = r.get("teaching_class_id") == null ? null : ((Number) r.get("teaching_class_id")).longValue();
                    classByStudent.putIfAbsent(sid, tc);
                });
        jdbc.update("DELETE FROM grade_final_snapshots WHERE policy_id=?", policyId);
        int snapshotCount = 0;
        for (FinalGradeVO row : report == null ? List.<FinalGradeVO>of() : report) {
            if (row.getStudentId() == null) continue;
            Long tc = classByStudent.get(row.getStudentId());
            String components;
            try {
                components = mapper.writeValueAsString(row.getComponents() == null ? List.of() : row.getComponents());
            } catch (Exception e) {
                log.debug("成绩快照分项序列化失败，回退空数组", e);
                components = "[]";
            }
            BigDecimal total = row.getFinalScore() == null ? BigDecimal.ZERO : row.getFinalScore();
            jdbc.update("INSERT INTO grade_final_snapshots(policy_id,course_id,student_id,teaching_class_id,total,components) VALUES(?,?,?,?,?,?)",
                    policyId, courseId, row.getStudentId(), tc, total, components);
            snapshotCount++;
        }
        LocalDateTime freezeAt = freezeDays != null && freezeDays > 0 ? LocalDateTime.now().plusDays(freezeDays) : null;
        jdbc.update("UPDATE grade_policies SET publish_status='PUBLISHED', published_at=NOW(), freeze_at=? WHERE id=?",
                freezeAt == null ? null : Timestamp.valueOf(freezeAt), policyId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("policyId", policyId);
        out.put("status", "PUBLISHED");
        out.put("snapshotCount", snapshotCount);
        out.put("freezeAt", freezeAt);
        return out;
    }

    @Transactional
    public Map<String, Object> changeFreeze(Long courseId, boolean freeze, Authentication auth) {
        requireManage(courseId, auth);
        Long policyId = policyId(courseId);
        String status = freeze ? "FROZEN" : "DRAFT";
        if (!freeze) {
            status = "PUBLISHED";
        }
        jdbc.update("UPDATE grade_policies SET publish_status=? WHERE id=?", status, policyId);
        jdbc.update("INSERT INTO operation_logs(user_id,username,module,action,target,target_id,created_at) VALUES(?,?,'GRADE',?,?,?,NOW())",
                auth.getPrincipal(), str(auth.getName()), freeze ? "GRADE_FREEZE" : "GRADE_UNFREEZE", "GRADE_POLICY", policyId);
        return Map.of("policyId", policyId, "status", status);
    }

    public List<Map<String, Object>> snapshots(Long courseId, Long studentId, Authentication auth) {
        requireManage(courseId, auth);
        return jdbc.queryForList("SELECT * FROM grade_final_snapshots WHERE course_id=? AND student_id=? ORDER BY snapshot_at DESC",
                courseId, studentId);
    }

    public Map<String, Object> mySnapshot(Long courseId, Authentication auth) {
        Long sid = (Long) auth.getPrincipal();
        List<Map<String, Object>> list = jdbc.queryForList(
                "SELECT s.* FROM grade_final_snapshots s JOIN grade_policies p ON p.id=s.policy_id " +
                "WHERE s.course_id=? AND s.student_id=? AND p.publish_status IN ('PUBLISHED','FROZEN') ORDER BY s.snapshot_at DESC LIMIT 1",
                courseId, sid);
        if (list.isEmpty()) {
            throw new BusinessException("成绩尚未公示");
        }
        Map<String, Object> out = new LinkedHashMap<>(list.get(0));
        out.put("frozen", jdbc.queryForObject("SELECT publish_status FROM grade_policies WHERE course_id=? ORDER BY is_default DESC, id DESC LIMIT 1",
                String.class, courseId));
        return out;
    }

    public Map<String, Object> exportXlsx(Long courseId, Long teachingClassId, Authentication auth) {
        requireManage(courseId, auth);
        List<FinalGradeVO> report = gradeService.courseReport(courseId);
        Map<Long, Long> classByStudent = new LinkedHashMap<>();
        jdbc.queryForList("SELECT student_id, teaching_class_id FROM course_enrollments WHERE course_id=? ORDER BY id DESC", courseId)
                .forEach(r -> classByStudent.putIfAbsent(((Number) r.get("student_id")).longValue(),
                        r.get("teaching_class_id") == null ? null : ((Number) r.get("teaching_class_id")).longValue()));
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("成绩");
            Row header = sheet.createRow(0);
            String[] cols = {"学生ID", "姓名", "教学班", "各维度", "总评", "提示"};
            for (int i = 0; i < cols.length; i++) header.createCell(i).setCellValue(cols[i]);
            int r = 1;
            for (FinalGradeVO row : report) {
                if (teachingClassId != null && !teachingClassId.equals(classByStudent.get(row.getStudentId()))) continue;
                Row cells = sheet.createRow(r++);
                cells.createCell(0).setCellValue(row.getStudentId() == null ? "" : String.valueOf(row.getStudentId()));
                cells.createCell(1).setCellValue(row.getStudentName() == null ? "" : row.getStudentName());
                Long tc = classByStudent.get(row.getStudentId());
                cells.createCell(2).setCellValue(tc == null ? "" : String.valueOf(tc));
                cells.createCell(3).setCellValue(componentsText(row.getComponents()));
                cells.createCell(4).setCellValue(row.getFinalScore() == null ? "" : row.getFinalScore().toPlainString());
                cells.createCell(5).setCellValue(row.getWarnings() == null ? "" : String.join("；", row.getWarnings()));
            }
            for (int i = 0; i < cols.length; i++) sheet.autoSizeColumn(i);
            wb.write(out);
            return Map.of("fileName", "grades-course-" + courseId + (teachingClassId == null ? "" : "-class-" + teachingClassId) + ".xlsx",
                    "contentType", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "bytes", out.toByteArray());
        } catch (Exception e) {
            throw new BusinessException("成绩 xlsx 导出失败: " + e.getMessage());
        }
    }

    private String componentsText(List<GradeComponentDetailVO> components) {
        if (components == null) return "";
        StringBuilder sb = new StringBuilder();
        for (GradeComponentDetailVO c : components) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(c.getName() != null ? c.getName() : c.getKey()).append('=')
                    .append(c.getScore() == null ? "" : c.getScore().toPlainString());
        }
        return sb.toString();
    }

    public List<Map<String, Object>> listAppeals(Long courseId, Authentication auth) {
        requireManage(courseId, auth);
        return jdbc.queryForList("SELECT * FROM grade_appeals WHERE course_id=? ORDER BY created_at DESC", courseId);
    }

    public Map<String, Object> createAppeal(Long courseId, Map<String, Object> body, Authentication auth) {
        Long sid = (Long) auth.getPrincipal();
        String reason = str(body.get("reason"));
        if (reason.isBlank()) throw new BusinessException("申诉理由不能为空");
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("INSERT INTO grade_appeals(course_id,student_id,component,reason) VALUES(?,?,?,?)", Statement.RETURN_GENERATED_KEYS);
            try {
                ps.setLong(1, courseId); ps.setLong(2, sid); ps.setString(3, str(body.get("component"))); ps.setString(4, reason);
                return ps;
            } catch (SQLException e) {
                ps.close();
                throw e;
            }
        }, kh);
        return jdbc.queryForMap("SELECT * FROM grade_appeals WHERE id=?", kh.getKey().longValue());
    }

    public Map<String, Object> handleAppeal(Long id, Map<String, Object> body, Authentication auth) {
        Map<String, Object> appeal = jdbc.queryForList("SELECT * FROM grade_appeals WHERE id=?", id).stream().findFirst()
                .orElseThrow(() -> new BusinessException(ApiCode.NOT_FOUND, "申诉不存在"));
        requireManage(((Number) appeal.get("course_id")).longValue(), auth);
        String status = str(body.get("status")).toUpperCase();
        if (!List.of("ACCEPTED", "REJECTED").contains(status)) throw new BusinessException("status 只能是 ACCEPTED/REJECTED");
        jdbc.update("UPDATE grade_appeals SET status=?, handler_id=?, result=?, handled_at=NOW() WHERE id=?",
                status, auth.getPrincipal(), str(body.get("result")), id);
        return jdbc.queryForMap("SELECT * FROM grade_appeals WHERE id=?", id);
    }

    public Map<String, Object> classReport(Long courseId, Long teachingClassId, Authentication auth) {
        requireManage(courseId, auth);
        List<FinalGradeVO> report = gradeService.courseReport(courseId);
        Map<Long, Long> classByStudent = new LinkedHashMap<>();
        jdbc.queryForList("SELECT student_id, teaching_class_id FROM course_enrollments WHERE course_id=? ORDER BY id DESC", courseId)
                .forEach(r -> classByStudent.putIfAbsent(((Number) r.get("student_id")).longValue(),
                        r.get("teaching_class_id") == null ? null : ((Number) r.get("teaching_class_id")).longValue()));
        List<Map<String, Object>> items = new ArrayList<>();
        for (FinalGradeVO row : report == null ? List.<FinalGradeVO>of() : report) {
            if (row.getStudentId() == null || !teachingClassId.equals(classByStudent.get(row.getStudentId()))) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("student_id", row.getStudentId());
            item.put("full_name", row.getStudentName());
            item.put("total", row.getFinalScore());
            item.put("components", row.getComponents());
            item.put("warnings", row.getWarnings());
            items.add(item);
        }
        return Map.of("courseId", courseId, "teachingClassId", teachingClassId, "students", items);
    }

    public List<Map<String, Object>> attendance(Long sessionId, Authentication auth) {
        Map<String, Object> session = jdbc.queryForList(
                "SELECT s.id, s.exam_paper_id, p.course_id FROM exam_sessions s JOIN exam_papers p ON p.id=s.exam_paper_id WHERE s.id=?",
                sessionId).stream().findFirst().orElseThrow(() -> new BusinessException(ApiCode.NOT_FOUND, "考试会话不存在"));
        Long courseId = ((Number) session.get("course_id")).longValue();
        requireManage(courseId, auth);
        List<Map<String, Object>> enrolled = jdbc.queryForList(
                "SELECT ce.student_id, u.full_name, ce.teaching_class_id FROM course_enrollments ce LEFT JOIN users u ON u.id=ce.student_id " +
                "WHERE ce.course_id=? AND ce.approval_status='APPROVED' AND ce.is_active=1", courseId);
        Map<Long, Map<String, Object>> att = new LinkedHashMap<>();
        jdbc.queryForList("SELECT * FROM exam_attendance WHERE session_id=?", sessionId)
                .forEach(a -> att.put(((Number) a.get("student_id")).longValue(), a));
        for (Map<String, Object> row : enrolled) {
            long sid = ((Number) row.get("student_id")).longValue();
            Map<String, Object> a = att.get(sid);
            row.put("status", a == null ? "PRESENT" : a.get("status"));
            row.put("reason", a == null ? null : a.get("reason"));
            row.put("examSessionId", sessionId);
        }
        return enrolled;
    }

    @Transactional
    public Map<String, Object> markAttendance(Long sessionId, Map<String, Object> body, Authentication auth) {
        attendance(sessionId, auth);
        Object records = body.get("records");
        List<Map<String, Object>> list = records instanceof List<?> l ? l.stream().map(o -> castMap(o)).toList() : List.of();
        for (Map<String, Object> r : list) {
            String status = str(r.get("status")).toUpperCase();
            if (!List.of("PRESENT", "ABSENT", "DEFERRED").contains(status)) throw new BusinessException("非法考勤状态");
            jdbc.update("INSERT INTO exam_attendance(session_id,student_id,status,reason,recorded_by) VALUES(?,?,?,?,?) " +
                    "ON DUPLICATE KEY UPDATE status=VALUES(status), reason=VALUES(reason), recorded_by=VALUES(recorded_by)",
                    sessionId, num(r.get("studentId")), status, str(r.get("reason")), auth.getPrincipal());
        }
        return Map.of("sessionId", sessionId, "updated", list.size());
    }

    @Transactional
    public Map<String, Object> createMakeup(Long sourceSessionId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> src = jdbc.queryForList(
                "SELECT s.*, p.course_id FROM exam_sessions s JOIN exam_papers p ON p.id=s.exam_paper_id WHERE s.id=?",
                sourceSessionId).stream().findFirst().orElseThrow(() -> new BusinessException("源考试会话不存在"));
        requireManage(((Number) src.get("course_id")).longValue(), auth);
        Long studentId = body.get("studentId") == null ? Long.valueOf(((Number) src.get("student_id")).longValue()) : num(body.get("studentId"));
        Long paperId = ((Number) src.get("exam_paper_id")).longValue();
        Integer maxAttempt = jdbc.queryForObject("SELECT COALESCE(MAX(attempt_number),0) FROM exam_sessions WHERE student_id=? AND exam_paper_id=?",
                Integer.class, studentId, paperId);
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO exam_sessions(exam_paper_id,student_id,status,attempt_number,is_makeup,makeup_of_session_id,teaching_class_id,start_time,question_order,option_orders,created_at,updated_at) " +
                    "VALUES(?,?,'STARTED',?,1,?,?,NOW(),?,?,NOW(),NOW())", Statement.RETURN_GENERATED_KEYS);
            try {
                ps.setLong(1, paperId); ps.setLong(2, studentId); ps.setInt(3, maxAttempt + 1);
                ps.setLong(4, sourceSessionId); ps.setObject(5, src.get("teaching_class_id"));
                ps.setString(6, src.get("question_order") == null ? null : String.valueOf(src.get("question_order")));
                ps.setString(7, src.get("option_orders") == null ? null : String.valueOf(src.get("option_orders")));
                return ps;
            } catch (SQLException e) {
                ps.close();
                throw e;
            }
        }, kh);
        return jdbc.queryForMap("SELECT * FROM exam_sessions WHERE id=?", kh.getKey().longValue());
    }

    public Map<String, Object> aggregate(Long paperId, Long studentId, Authentication auth) {
        Map<String, Object> paper = jdbc.queryForList("SELECT course_id, makeup_aggregate FROM exam_papers WHERE id=?", paperId)
                .stream().findFirst().orElseThrow(() -> new BusinessException("试卷不存在"));
        requireManage(((Number) paper.get("course_id")).longValue(), auth);
        List<Map<String, Object>> sessions = jdbc.queryForList(
                "SELECT id,total_score,is_makeup FROM exam_sessions WHERE exam_paper_id=? AND student_id=? AND total_score IS NOT NULL ORDER BY id",
                paperId, studentId);
        Double score = null;
        if (!sessions.isEmpty()) {
            String rule = String.valueOf(paper.get("makeup_aggregate"));
            if ("LAST".equalsIgnoreCase(rule)) {
                score = ((Number) sessions.get(sessions.size() - 1).get("total_score")).doubleValue();
            } else {
                score = sessions.stream().mapToDouble(s -> ((Number) s.get("total_score")).doubleValue()).max().orElse(0);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("paperId", paperId);
        out.put("studentId", studentId);
        out.put("rule", paper.get("makeup_aggregate"));
        out.put("score", score);
        out.put("sessionCount", sessions.size());
        return out;
    }

    private Long policyId(Long courseId) {
        return jdbc.queryForObject("SELECT id FROM grade_policies WHERE course_id=? ORDER BY is_default DESC, id DESC LIMIT 1",
                Long.class, courseId);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object o) {
        if (o instanceof Map<?, ?> m) return (Map<String, Object>) m;
        throw new BusinessException("records 元素格式错误");
    }

    private String str(Object o) { return o == null ? "" : String.valueOf(o); }
    private Long num(Object o) { return o == null ? null : ((Number) o).longValue(); }
}