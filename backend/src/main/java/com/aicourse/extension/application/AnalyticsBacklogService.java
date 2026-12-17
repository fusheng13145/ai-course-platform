package com.aicourse.extension.application;

import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class AnalyticsBacklogService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AnalyticsBacklogService.class);

    private final JdbcTemplate jdbc;
    private final CourseAccessControl access;
    private final ObjectMapper mapper;

    public AnalyticsBacklogService(JdbcTemplate jdbc, CourseAccessControl access, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.access = access;
        this.mapper = mapper;
    }

    // ===================== L2-09 考试分析 =====================

    @Transactional
    public Map<String, Object> examAnalysis(Long examPaperId, Authentication auth) {
        Map<String, Object> paper = jdbc.queryForList("SELECT id,course_id,title FROM exam_papers WHERE id=?", examPaperId)
                .stream().findFirst().orElseThrow(() -> new BusinessException(ApiCode.NOT_FOUND, "试卷不存在"));
        Long courseId = ((Number) paper.get("course_id")).longValue();
        access.assertCanManageCourse(courseId, auth);
        List<Map<String, Object>> sessions = jdbc.queryForList(
                "SELECT id,student_id,total_score,answers FROM exam_sessions WHERE exam_paper_id=? AND status IN ('SUBMITTED','GRADED','TIMEOUT') AND total_score IS NOT NULL ORDER BY total_score DESC",
                examPaperId);
        List<Double> scores = sessions.stream().map(s -> ((Number) s.get("total_score")).doubleValue()).toList();
        double avg = scores.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double std = scores.isEmpty() ? 0 : Math.sqrt(scores.stream().mapToDouble(x -> (x - avg) * (x - avg)).average().orElse(0));
        List<Map<String, Object>> eqs = jdbc.queryForList(
                "SELECT eq.question_id, eq.points, q.content, q.correct_answers, q.knowledge_points, q.difficulty " +
                "FROM exam_questions eq JOIN questions q ON q.id=eq.question_id WHERE eq.exam_paper_id=? ORDER BY eq.order_index", examPaperId);
        int n = sessions.size();
        int groupSize = Math.max(1, (int) Math.round(n * 0.27));
        Set<Long> top = new HashSet<>(), bottom = new HashSet<>();
        for (int i = 0; i < groupSize && i < n; i++) {
            top.add(((Number) sessions.get(i).get("student_id")).longValue());
            bottom.add(((Number) sessions.get(n - 1 - i).get("student_id")).longValue());
        }
        List<Map<String, Object>> items = new ArrayList<>();
        List<Map<String, Object>> anomalies = new ArrayList<>();
        Set<String> covered = new HashSet<>();
        for (Map<String, Object> eq : eqs) {
            Long qid = ((Number) eq.get("question_id")).longValue();
            int answered = 0, correct = 0, topCorrect = 0, topN = 0, bottomCorrect = 0, bottomN = 0;
            for (Map<String, Object> s : sessions) {
                Map<String, Object> ans = parseMap(s.get("answers"));
                Object given = ans.get(String.valueOf(qid));
                if (given == null) continue;
                answered++;
                boolean ok = sameAnswer(given, eq.get("correct_answers"));
                if (ok) correct++;
                long sid = ((Number) s.get("student_id")).longValue();
                if (top.contains(sid)) { topN++; if (ok) topCorrect++; }
                if (bottom.contains(sid)) { bottomN++; if (ok) bottomCorrect++; }
            }
            double rate = answered == 0 ? 0 : (double) correct / answered;
            double discrimination = (topN == 0 || bottomN == 0) ? 0 : ((double) topCorrect / topN - (double) bottomCorrect / bottomN);
            rate = round3(rate); discrimination = round3(discrimination);
            jdbc.update("UPDATE questions SET correct_rate=?, discrimination=? WHERE id=?", rate * 100, discrimination, qid);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("questionId", qid); row.put("points", eq.get("points")); row.put("content", eq.get("content"));
            row.put("answered", answered); row.put("correctRate", rate); row.put("difficulty", rate);
            row.put("discrimination", discrimination); row.put("knowledgePoints", parseStringList(eq.get("knowledge_points")));
            boolean anomaly = answered > 0 && (rate < 0.2 || rate > 0.95 || discrimination < 0.1);
            row.put("anomaly", anomaly);
            if (anomaly) anomalies.add(Map.of("questionId", qid, "reason", rate < 0.2 ? "正确率过低" : rate > 0.95 ? "正确率过高" : "区分度不足"));
            items.add(row);
            covered.addAll(parseStringList(eq.get("knowledge_points")));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("examPaperId", examPaperId); out.put("courseId", courseId); out.put("title", paper.get("title"));
        out.put("participantCount", n); out.put("average", round2(avg)); out.put("stdDev", round2(std));
        out.put("questions", items); out.put("knowledgeCoverage", new ArrayList<>(covered)); out.put("anomalies", anomalies);
        return out;
    }

    public Map<String, Object> examAnalysisXlsx(Long examPaperId, Authentication auth) {
        Map<String, Object> report = examAnalysis(examPaperId, auth);
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("考试分析");
            Row h = sheet.createRow(0);
            String[] cols = {"题号", "题目ID", "作答人数", "正确率", "难度", "区分度", "异常", "知识点"};
            for (int i = 0; i < cols.length; i++) h.createCell(i).setCellValue(cols[i]);
            int r = 1;
            for (Map<String, Object> q : castList(report.get("questions"))) {
                Row row = sheet.createRow(r++);
                row.createCell(0).setCellValue(r - 1);
                row.createCell(1).setCellValue(String.valueOf(q.get("questionId")));
                row.createCell(2).setCellValue(String.valueOf(q.get("answered")));
                row.createCell(3).setCellValue(String.valueOf(q.get("correctRate")));
                row.createCell(4).setCellValue(String.valueOf(q.get("difficulty")));
                row.createCell(5).setCellValue(String.valueOf(q.get("discrimination")));
                row.createCell(6).setCellValue(String.valueOf(q.get("anomaly")));
                row.createCell(7).setCellValue(String.valueOf(q.get("knowledgePoints")));
            }
            wb.write(out);
            return Map.of("fileName", "exam-analysis-" + examPaperId + ".xlsx", "bytes", out.toByteArray());
        } catch (Exception e) {
            throw new BusinessException("考试分析导出失败: " + e.getMessage());
        }
    }

    // ===================== L2-10 课程运行报告 =====================

    @Transactional
    public Map<String, Object> generateCourseReport(Long courseId, Map<String, Object> body, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        String periodType = str(body.get("periodType")).toUpperCase();
        if (!List.of("WEEK", "MONTH").contains(periodType)) throw new BusinessException("periodType 只能是 WEEK/MONTH");
        LocalDate start = body.get("periodStart") == null ? LocalDate.now().withDayOfMonth(1) : LocalDate.parse(str(body.get("periodStart")));
        LocalDate end = body.get("periodEnd") == null ? start.plusDays("WEEK".equals(periodType) ? 6 : 30) : LocalDate.parse(str(body.get("periodEnd")));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("courseId", courseId); payload.put("periodType", periodType);
        payload.put("periodStart", start.toString()); payload.put("periodEnd", end.toString());
        Map<String, Object> metrics = new LinkedHashMap<>();
        long enrolled = count("SELECT COUNT(*) FROM course_enrollments WHERE course_id=? AND approval_status='APPROVED' AND is_active=1", courseId);
        long active = count("SELECT COUNT(DISTINCT user_id) FROM learning_records WHERE course_id=? AND created_at>=? AND created_at<=?", courseId, start, end.plusDays(1));
        metrics.put("enrolled", enrolled);
        metrics.put("activeStudents", enrolled == 0 ? "未采集" : active);
        metrics.put("participationRate", enrolled == 0 ? "未采集" : round3((double) active / enrolled));
        long taskTotal = count("SELECT COUNT(*) FROM chapter_items WHERE course_id=? AND is_published=1 AND is_task_point=1", courseId);
        long taskDone = count("SELECT COUNT(*) FROM chapter_item_progress p JOIN chapter_items i ON i.id=p.item_id WHERE i.course_id=? AND p.completed=1 AND p.completed_at>=? AND p.completed_at<=?", courseId, start, end.plusDays(1));
        metrics.put("taskCompletionRate", taskTotal == 0 ? "未采集" : round3((double) taskDone / Math.max(1, enrolled * taskTotal)));
        metrics.put("submissions", count("SELECT COUNT(*) FROM submissions s JOIN tasks t ON t.id=s.task_id WHERE t.course_id=? AND s.submitted_at>=? AND s.submitted_at<=?", courseId, start, end.plusDays(1)));
        Double avgScore = jdbc.queryForObject("SELECT AVG(s.total_score) FROM exam_sessions s JOIN exam_papers p ON p.id=s.exam_paper_id WHERE p.course_id=? AND s.submit_time>=? AND s.submit_time<=?", Double.class, courseId, start, end.plusDays(1));
        metrics.put("examAverage", avgScore == null ? "未采集" : round2(avgScore));
        metrics.put("aiCalls", count("SELECT COUNT(*) FROM ai_call_logs WHERE course_id=? AND created_at>=? AND created_at<=?", courseId, start, end.plusDays(1)));
        metrics.put("riskStudents", riskStudents(courseId).size());
        payload.put("metrics", metrics);
        payload.put("generatedAt", java.time.LocalDateTime.now().toString());
        jdbc.update("INSERT INTO course_operation_reports(course_id,period_type,period_start,period_end,payload,generated_by) VALUES(?,?,?,?,?,?)",
                courseId, periodType, Date.valueOf(start), Date.valueOf(end), json(payload), auth.getPrincipal());
        return payload;
    }

    public List<Map<String, Object>> listReports(Long courseId, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        return jdbc.queryForList("SELECT id,course_id,period_type,period_start,period_end,payload,generated_by,created_at FROM course_operation_reports WHERE course_id=? ORDER BY id DESC LIMIT 20", courseId);
    }

    public Map<String, Object> reportXlsx(Long reportId, Authentication auth) {
        Map<String, Object> row = jdbc.queryForList("SELECT * FROM course_operation_reports WHERE id=?", reportId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("报告不存在"));
        access.assertCanManageCourse(((Number) row.get("course_id")).longValue(), auth);
        Map<String, Object> payload = parseMap(row.get("payload"));
        Map<String, Object> metrics = parseMap(payload.get("metrics"));
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("课程运行报告");
            Row h = sheet.createRow(0); h.createCell(0).setCellValue("指标"); h.createCell(1).setCellValue("值");
            int r = 1;
            for (Map.Entry<String, Object> e : metrics.entrySet()) {
                Row row2 = sheet.createRow(r++);
                row2.createCell(0).setCellValue(e.getKey());
                row2.createCell(1).setCellValue(String.valueOf(e.getValue()));
            }
            wb.write(out);
            return Map.of("fileName", "course-report-" + reportId + ".xlsx", "bytes", out.toByteArray());
        } catch (Exception e) {
            throw new BusinessException("报告导出失败: " + e.getMessage());
        }
    }

    // ===================== L2-11 教学班画像与阈值 =====================

    public Map<String, Object> classAnalytics(Long courseId, Long teachingClassId, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        List<Map<String, Object>> students = jdbc.queryForList(
                "SELECT ce.student_id, u.full_name, ce.final_score, ce.attendance_score, ce.assignment_score, ce.exam_score " +
                "FROM course_enrollments ce LEFT JOIN users u ON u.id=ce.student_id " +
                "WHERE ce.course_id=? AND ce.teaching_class_id=? AND ce.approval_status='APPROVED' AND ce.is_active=1", courseId, teachingClassId);
        Map<String, Map<String, Object>> thresholds = new LinkedHashMap<>();
        jdbc.queryForList("SELECT dimension,warn_value,critical_value FROM course_risk_thresholds WHERE course_id=?", courseId)
                .forEach(t -> thresholds.put(String.valueOf(t.get("dimension")), t));
        double warn = thresholds.containsKey("FINAL_SCORE") ? ((Number) thresholds.get("FINAL_SCORE").get("warn_value")).doubleValue() : 60;
        double critical = thresholds.containsKey("FINAL_SCORE") ? ((Number) thresholds.get("FINAL_SCORE").get("critical_value")).doubleValue() : 45;
        int low = 0, warnCount = 0, criticalCount = 0, missing = 0;
        for (Map<String, Object> s : students) {
            Object score = s.get("final_score");
            if (score == null) { missing++; s.put("riskLevel", "NO_DATA"); continue; }
            double v = ((Number) score).doubleValue();
            String level = v < critical ? "CRITICAL" : v < warn ? "WARN" : "OK";
            s.put("riskLevel", level);
            if ("CRITICAL".equals(level)) criticalCount++; else if ("WARN".equals(level)) warnCount++; else low++;
        }
        Double avg = students.stream().filter(s -> s.get("final_score") != null)
                .mapToDouble(s -> ((Number) s.get("final_score")).doubleValue()).average().stream().boxed().findFirst().orElse(null);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("courseId", courseId);
        out.put("teachingClassId", teachingClassId);
        out.put("studentCount", students.size());
        out.put("average", avg);
        out.put("riskSummary", Map.of("OK", low, "WARN", warnCount, "CRITICAL", criticalCount, "NO_DATA", missing));
        out.put("thresholds", thresholds);
        out.put("students", students);
        return out;
    }

    @Transactional
    public Map<String, Object> saveThresholds(Long courseId, Map<String, Object> body, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        Object items = body.get("items");
        if (!(items instanceof List<?> list) || list.isEmpty()) throw new BusinessException("items 不能为空");
        for (Object o : list) {
            Map<String, Object> t = castMap(o);
            double warn = ((Number) t.get("warn")).doubleValue(), critical = ((Number) t.get("critical")).doubleValue();
            if (critical > warn) throw new BusinessException("critical 不能大于 warn");
            jdbc.update("INSERT INTO course_risk_thresholds(course_id,dimension,warn_value,critical_value,updated_by) VALUES(?,?,?,?,?) " +
                            "ON DUPLICATE KEY UPDATE warn_value=VALUES(warn_value), critical_value=VALUES(critical_value), updated_by=VALUES(updated_by)",
                    courseId, str(t.get("dimension")).toUpperCase(), warn, critical, auth.getPrincipal());
        }
        return Map.of("courseId", courseId, "thresholds", jdbc.queryForList("SELECT * FROM course_risk_thresholds WHERE course_id=?", courseId));
    }

    // ===================== L2-12 讨论 =====================

    public Map<String, Object> acceptPost(Long postId, Authentication auth) {
        Map<String, Object> post = jdbc.queryForList(
                "SELECT p.id,p.topic_id,t.course_id FROM discussion_posts p JOIN discussion_topics t ON t.id=p.topic_id WHERE p.id=?", postId)
                .stream().findFirst().orElseThrow(() -> new BusinessException("回复不存在"));
        access.assertCanManageCourse(((Number) post.get("course_id")).longValue(), auth);
        jdbc.update("UPDATE discussion_posts SET is_accepted=1, accepted_by=?, accepted_at=NOW() WHERE id=?", auth.getPrincipal(), postId);
        return jdbc.queryForMap("SELECT id,topic_id,is_accepted,accepted_by,accepted_at FROM discussion_posts WHERE id=?", postId);
    }

    public Map<String, Object> wordCloud(Long topicId, Authentication auth) {
        Map<String, Object> topic = jdbc.queryForList("SELECT course_id,title,content FROM discussion_topics WHERE id=?", topicId)
                .stream().findFirst().orElseThrow(() -> new BusinessException("话题不存在"));
        boolean staff = hasAnyRole(auth, "TEACHER", "ADMIN");
        if (staff) {
            access.assertCanManageCourse(((Number) topic.get("course_id")).longValue(), auth);
        } else {
            Integer enrolled = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM course_enrollments WHERE course_id=? AND student_id=? AND approval_status='APPROVED' AND is_active=1",
                    Integer.class, topic.get("course_id"), (Long) auth.getPrincipal());
            if (enrolled == null || enrolled == 0) throw new BusinessException(ApiCode.FORBIDDEN, "未选课，无权查看该话题词云");
        }
        StringBuilder text = new StringBuilder(str(topic.get("title"))).append(' ').append(str(topic.get("content")));
        jdbc.queryForList("SELECT content FROM discussion_posts WHERE topic_id=? AND (moderation_status IS NULL OR moderation_status='APPROVED')", topicId)
                .forEach(p -> text.append(' ').append(str(p.get("content"))));
        Map<String, Integer> freq = new LinkedHashMap<>();
        String cleaned = text.toString().replaceAll("[^\\u4e00-\\u9fa5A-Za-z0-9]", " ");
        for (String token : cleaned.split("\\s+")) {
            if (token.length() >= 2) freq.merge(token, 1, Integer::sum);
            if (token.matches("[\\u4e00-\\u9fa5]{4,}")) {
                for (int i = 0; i + 2 <= token.length(); i++) {
                    String bg = token.substring(i, i + 2);
                    if (!Set.of("我们", "这个", "可以", "就是", "因为", "所以", "一个", "没有", "不是", "什么").contains(bg)) freq.merge(bg, 1, Integer::sum);
                }
            }
        }
        List<Map<String, Object>> words = freq.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(50)
                .map(e -> Map.<String, Object>of("word", e.getKey(), "count", e.getValue())).toList();
        return Map.of("topicId", topicId, "words", words, "stopwordFiltered", true);
    }

    public Map<String, Object> getDiscussionRules(Long courseId, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        List<Map<String, Object>> r = jdbc.queryForList("SELECT * FROM discussion_rules WHERE course_id=?", courseId);
        return r.isEmpty() ? Map.of("courseId", courseId, "minChars", 2, "maxChars", 2000, "dailyPostLimit", 20, "duplicateThreshold", 0.90) : r.get(0);
    }

    @Transactional
    public Map<String, Object> saveDiscussionRules(Long courseId, Map<String, Object> body, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        int min = intVal(body.get("minChars"), 2), max = intVal(body.get("maxChars"), 2000);
        int daily = intVal(body.get("dailyPostLimit"), 20);
        double dup = body.get("duplicateThreshold") == null ? 0.9 : ((Number) body.get("duplicateThreshold")).doubleValue();
        if (min < 1 || max < min || daily < 1 || dup < 0.5 || dup > 1.0) throw new BusinessException("讨论规则参数不合法");
        jdbc.update("INSERT INTO discussion_rules(course_id,min_chars,max_chars,daily_post_limit,duplicate_threshold,updated_by) VALUES(?,?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE min_chars=VALUES(min_chars), max_chars=VALUES(max_chars), daily_post_limit=VALUES(daily_post_limit), duplicate_threshold=VALUES(duplicate_threshold), updated_by=VALUES(updated_by)",
                courseId, min, max, daily, dup, auth.getPrincipal());
        return jdbc.queryForMap("SELECT * FROM discussion_rules WHERE course_id=?", courseId);
    }

    public Map<String, Object> checkDiscussionPost(Long courseId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> rules = jdbc.queryForList("SELECT * FROM discussion_rules WHERE course_id=?", courseId).stream().findFirst()
                .orElse(Map.of("min_chars", 2, "max_chars", 2000, "daily_post_limit", 20, "duplicate_threshold", 0.9));
        String text = str(body.get("content")).trim();
        int min = intVal(rules.get("min_chars"), 2), max = intVal(rules.get("max_chars"), 2000), daily = intVal(rules.get("daily_post_limit"), 20);
        double dup = rules.get("duplicate_threshold") == null ? 0.9 : ((Number) rules.get("duplicate_threshold")).doubleValue();
        List<String> violations = new ArrayList<>();
        if (text.length() < min) violations.add("字数少于下限 " + min);
        if (text.length() > max) violations.add("字数超过上限 " + max);
        long today = count("SELECT COUNT(*) FROM discussion_posts WHERE author_id=? AND created_at>=CURDATE()", auth.getPrincipal());
        if (today >= daily) violations.add("今日发帖已达上限 " + daily);
        List<Map<String, Object>> recent = jdbc.queryForList("SELECT content FROM discussion_posts WHERE author_id=? ORDER BY id DESC LIMIT 20", auth.getPrincipal());
        Set<String> shingles = shingles(text);
        for (Map<String, Object> p : recent) {
            Set<String> other = shingles(str(p.get("content")));
            if (!shingles.isEmpty() && !other.isEmpty()) {
                Set<String> inter = new HashSet<>(shingles); inter.retainAll(other);
                Set<String> union = new HashSet<>(shingles); union.addAll(other);
                double sim = (double) inter.size() / union.size();
                if (sim >= dup) { violations.add("与历史发帖重复度 " + round3(sim)); break; }
            }
        }
        return Map.of("allowed", violations.isEmpty(), "violations", violations, "todayCount", today, "dailyPostLimit", daily);
    }

    private Set<String> shingles(String text) {
        Set<String> out = new HashSet<>();
        String t = text.replaceAll("\\s+", "");
        for (int i = 0; i + 2 <= t.length(); i++) out.add(t.substring(i, i + 2));
        return out;
    }

    // ===================== L2-13 抢答 =====================

    @Transactional
    public Map<String, Object> configureRush(Long rushId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> act = jdbc.queryForList("SELECT course_id,round FROM classroom_rush_activities WHERE id=?", rushId)
                .stream().findFirst().orElseThrow(() -> new BusinessException("抢答不存在"));
        access.assertCanManageCourse(((Number) act.get("course_id")).longValue(), auth);
        Object ruleRaw = body.get("scoreRule");
        List<Map<String, Object>> rule = ruleRaw instanceof List<?> l ? l.stream().map(this::castMap).toList() : List.of();
        if (rule.isEmpty()) throw new BusinessException("scoreRule 不能为空，如 [{rank:1,score:10}]");
        int round = body.get("round") == null ? 1 : ((Number) body.get("round")).intValue();
        if (round < 1) throw new BusinessException("round 须 >=1");
        jdbc.update("UPDATE classroom_rush_activities SET score_rule=?, round=?, parent_id=COALESCE(?, parent_id) WHERE id=?",
                json(rule), round, num(body.get("parentId")), rushId);
        return jdbc.queryForMap("SELECT id,round,score_rule,parent_id,teaching_class_id FROM classroom_rush_activities WHERE id=?", rushId);
    }

    @Transactional
    public Map<String, Object> joinRush(Long rushId, Authentication auth) {
        Long sid = (Long) auth.getPrincipal();
        Map<String, Object> act = jdbc.queryForList("SELECT * FROM classroom_rush_activities WHERE id=?", rushId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("抢答不存在"));
        int round = act.get("round") == null ? 1 : ((Number) act.get("round")).intValue();
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM classroom_rush_participants WHERE activity_id=? AND student_id=? AND round=?", Integer.class, rushId, sid, round);
        if (existing != null && existing > 0) return jdbc.queryForMap("SELECT * FROM classroom_rush_participants WHERE activity_id=? AND student_id=? AND round=?", rushId, sid, round);
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM classroom_rush_participants WHERE activity_id=? AND round=?", Integer.class, rushId, round);
        int rank = (count == null ? 0 : count) + 1;
        List<Map<String, Object>> rule = parseListMap(act.get("score_rule"));
        double score = 0;
        for (Map<String, Object> r : rule) if (intVal(r.get("rank"), -1) == rank) score = ((Number) r.get("score")).doubleValue();
        jdbc.update("INSERT INTO classroom_rush_participants(activity_id,student_id,round,rank_no,score) VALUES(?,?,?,?,?)", rushId, sid, round, rank, score);
        return jdbc.queryForMap("SELECT * FROM classroom_rush_participants WHERE activity_id=? AND student_id=? AND round=?", rushId, sid, round);
    }

    public List<Map<String, Object>> rushLeaderboard(Long rushId, Authentication auth) {
        Map<String, Object> act = jdbc.queryForList("SELECT course_id FROM classroom_rush_activities WHERE id=?", rushId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("抢答不存在"));
        access.assertCanManageCourse(((Number) act.get("course_id")).longValue(), auth);
        return jdbc.queryForList("SELECT r.*, u.full_name FROM classroom_rush_participants r LEFT JOIN users u ON u.id=r.student_id WHERE r.activity_id=? ORDER BY r.round,r.rank_no", rushId);
    }

    @Transactional
    public Map<String, Object> randomPick(Long courseId, Map<String, Object> body, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        Long tcId = num(body.get("teachingClassId"));
        Long activityId = num(body.get("activityId"));
        int round = body.get("round") == null ? 1 : ((Number) body.get("round")).intValue();
        List<Map<String, Object>> students = tcId == null
                ? jdbc.queryForList("SELECT student_id FROM course_enrollments WHERE course_id=? AND approval_status='APPROVED' AND is_active=1 AND student_id NOT IN (SELECT student_id FROM random_student_picks WHERE course_id=? AND activity_id<=>? AND round=?)", courseId, courseId, activityId, round)
                : jdbc.queryForList("SELECT student_id FROM course_enrollments WHERE course_id=? AND teaching_class_id=? AND approval_status='APPROVED' AND is_active=1 AND student_id NOT IN (SELECT student_id FROM random_student_picks WHERE course_id=? AND activity_id<=>? AND round=?)", courseId, tcId, courseId, activityId, round);
        if (students.isEmpty()) throw new BusinessException("本轮可选学生已抽完");
        Map<String, Object> chosen = students.get((int) (System.nanoTime() % students.size()));
        Long sid = ((Number) chosen.get("student_id")).longValue();
        jdbc.update("INSERT INTO random_student_picks(course_id,teaching_class_id,student_id,activity_id,round,picked_by) VALUES(?,?,?,?,?,?)",
                courseId, tcId, sid, activityId, round, auth.getPrincipal());
        return jdbc.queryForMap("SELECT * FROM random_student_picks WHERE id=LAST_INSERT_ID()");
    }

    public Map<String, Object> scorePick(Long pickId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> pick = jdbc.queryForList("SELECT * FROM random_student_picks WHERE id=?", pickId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("抽选记录不存在"));
        access.assertCanManageCourse(((Number) pick.get("course_id")).longValue(), auth);
        jdbc.update("UPDATE random_student_picks SET score=?, note=?, picked_by=? WHERE id=?",
                body.get("score"), str(body.get("note")), auth.getPrincipal(), pickId);
        return jdbc.queryForMap("SELECT * FROM random_student_picks WHERE id=?", pickId);
    }

    // ===================== L2-16 作业分组与按组批阅 =====================

    @Transactional
    public Map<String, Object> setTaskGroupMode(Long taskId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> task = jdbc.queryForList("SELECT course_id FROM tasks WHERE id=?", taskId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("作业不存在"));
        access.assertCanManageCourse(((Number) task.get("course_id")).longValue(), auth);
        String mode = str(body.get("groupMode")).toUpperCase();
        if (!List.of("INDIVIDUAL", "GROUP").contains(mode)) throw new BusinessException("groupMode 只能是 INDIVIDUAL/GROUP");
        Long groupId = num(body.get("groupId"));
        if (groupId != null && !exists("SELECT COUNT(*) FROM course_groups WHERE id=? AND course_id=?", groupId, task.get("course_id"))) {
            throw new BusinessException("分组不属于该课程");
        }
        jdbc.update("UPDATE tasks SET group_mode=?, group_id=? WHERE id=?", mode, groupId, taskId);
        return jdbc.queryForMap("SELECT id,group_mode,group_id FROM tasks WHERE id=?", taskId);
    }

    @Transactional
    public Map<String, Object> gradeByGroup(Long taskId, Long groupId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> task = jdbc.queryForList("SELECT course_id,max_score FROM tasks WHERE id=?", taskId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("作业不存在"));
        access.assertCanManageCourse(((Number) task.get("course_id")).longValue(), auth);
        double score = ((Number) body.get("score")).doubleValue();
        double max = task.get("max_score") == null ? 100 : ((Number) task.get("max_score")).doubleValue();
        if (score < 0 || score > max) throw new BusinessException("分数超出范围");
        List<Map<String, Object>> members = jdbc.queryForList("SELECT student_id FROM course_group_members WHERE group_id=?", groupId);
        int updated = 0;
        for (Map<String, Object> m : members) {
            updated += jdbc.update("UPDATE submissions SET score=?, feedback=?, status='GRADED', graded_at=NOW(), grader_id=?, group_id=? WHERE task_id=? AND student_id=?",
                    score, str(body.get("feedback")), auth.getPrincipal(), groupId, taskId, m.get("student_id"));
        }
        return Map.of("taskId", taskId, "groupId", groupId, "score", score, "updated", updated);
    }

    // ===================== L2-14 资源推荐 =====================

    public List<Map<String, Object>> recommendResources(Long courseId, Authentication auth) {
        Long sid = (Long) auth.getPrincipal();
        List<Map<String, Object>> recs = jdbc.queryForList(
                "SELECT DISTINCT r.id resource_id, r.file_name, r.file_type, r.url, kp.id knowledge_point_id, kp.name knowledge_point_name " +
                "FROM wrong_questions w JOIN knowledge_point_resources kpr ON kpr.knowledge_point_id IN (SELECT kp2.id FROM knowledge_points kp2 WHERE kp2.course_id=? AND (w.reason LIKE CONCAT('%', kp2.name, '%') OR w.ai_analysis LIKE CONCAT('%', kp2.name, '%'))) " +
                "JOIN knowledge_points kp ON kp.id=kpr.knowledge_point_id JOIN resources r ON r.id=kpr.resource_id " +
                "WHERE w.student_id=? AND w.course_id=? AND w.mastered=0 AND r.lifecycle_status='PUBLISHED' LIMIT 20", courseId, sid, courseId);
        if (recs.isEmpty()) {
            recs = jdbc.queryForList(
                    "SELECT DISTINCT r.id resource_id, r.file_name, r.file_type, r.url, kp.id knowledge_point_id, kp.name knowledge_point_name " +
                    "FROM knowledge_point_resources kpr JOIN knowledge_points kp ON kp.id=kpr.knowledge_point_id JOIN resources r ON r.id=kpr.resource_id " +
                    "WHERE kp.course_id=? AND r.lifecycle_status='PUBLISHED' LIMIT 10", courseId);
        }
        return recs;
    }

    public Map<String, Object> clickRecommendation(Long courseId, Map<String, Object> body, Authentication auth) {
        jdbc.update("INSERT INTO resource_recommendation_clicks(course_id,student_id,resource_id,knowledge_point_id) VALUES(?,?,?,?)",
                courseId, auth.getPrincipal(), num(body.get("resourceId")), num(body.get("knowledgePointId")));
        Long clicks = jdbc.queryForObject("SELECT COUNT(*) FROM resource_recommendation_clicks WHERE course_id=? AND resource_id=?",
                Long.class, courseId, num(body.get("resourceId")));
        return Map.of("clicked", true, "resourceClicks", clicks == null ? Long.valueOf(0L) : clicks);
    }

    // ===================== L2-19 题库区分度 =====================

    public List<Map<String, Object>> questionStats(Long courseId, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        return jdbc.queryForList(
                "SELECT id,content,type,difficulty,usage_count,correct_rate,discrimination FROM questions WHERE course_id=? AND is_active=1 ORDER BY id", courseId);
    }

    // ===================== helpers =====================

    private List<Map<String, Object>> riskStudents(Long courseId) {
        return jdbc.queryForList("SELECT student_id,final_score FROM course_enrollments WHERE course_id=? AND approval_status='APPROVED' AND is_active=1 AND final_score IS NOT NULL AND final_score<60", courseId);
    }

    private boolean hasAnyRole(Authentication auth, String... roles) {
        for (String r : roles) if (com.aicourse.shared.security.AccessSupport.hasRole(auth, r)) return true;
        return false;
    }

    private boolean exists(String sql, Object... args) { return count(sql, args) > 0; }
    private long count(String sql, Object... args) { Long n = jdbc.queryForObject(sql, Long.class, args); return n == null ? 0 : n; }

    private boolean sameAnswer(Object given, Object correct) {
        if (given == null || correct == null) return false;
        Set<String> a = tokens(given), b = tokens(correct);
        return !b.isEmpty() && a.equals(b);
    }

    private Set<String> tokens(Object value) {
        String s = String.valueOf(value).replace("[", "").replace("]", "").replace("\"", "").trim();
        Set<String> out = new HashSet<>();
        for (String p : s.split("[,;\\s]+")) if (!p.isBlank()) out.add(p.trim().toUpperCase());
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object o) { return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of(); }
    private Map<String, Object> parseMap(Object json) {
        if (json == null) return new LinkedHashMap<>();
        try { return mapper.readValue(String.valueOf(json), new TypeReference<Map<String, Object>>() {}); }
        catch (Exception e) { log.debug("JSON 解析失败，返回空映射", e); return new LinkedHashMap<>(); }
    }
    private List<Map<String, Object>> parseListMap(Object json) {
        if (json == null) return List.of();
        try { return mapper.readValue(String.valueOf(json), new TypeReference<List<Map<String, Object>>>() {}); }
        catch (Exception e) { log.debug("JSON 解析失败，返回空列表", e); return List.of(); }
    }
    private List<String> parseStringList(Object json) {
        if (json == null) return List.of();
        String s = String.valueOf(json).trim();
        try {
            if (s.startsWith("[")) return mapper.readValue(s, new TypeReference<List<String>>() {});
        } catch (Exception e) { log.debug("解析失败，使用回退路径", e); }
        List<String> out = new ArrayList<>();
        for (String p : s.split("[,;]")) if (!p.isBlank()) out.add(p.replace("\"", "").trim());
        return out;
    }
    private List<Map<String, Object>> castList(Object o) {
        if (o instanceof List<?> l) return l.stream().map(this::castMap).toList();
        return List.of();
    }
    private String json(Object v) { try { return mapper.writeValueAsString(v); } catch (Exception e) { log.debug("JSON 序列化失败", e); return "{}"; } }
    private String str(Object o) { return o == null ? "" : String.valueOf(o); }
    private Long num(Object o) { return o == null ? null : ((Number) o).longValue(); }
    private int intVal(Object o, int def) { return o == null ? def : ((Number) o).intValue(); }
    private double round3(double v) { return Math.round(v * 1000.0) / 1000.0; }
    private double round2(double v) { return Math.round(v * 100.0) / 100.0; }
}