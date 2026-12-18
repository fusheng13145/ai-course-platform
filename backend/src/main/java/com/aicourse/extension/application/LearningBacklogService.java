package com.aicourse.extension.application;

import com.aicourse.course.domain.chapter.ChapterOutlineComponent;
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

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

@Service
public class LearningBacklogService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(LearningBacklogService.class);

    private final JdbcTemplate jdbc;
    private final CourseAccessControl access;
    private final ObjectMapper mapper;
    private final ChapterOutlineComponent chapterOutline;

    public LearningBacklogService(JdbcTemplate jdbc, CourseAccessControl access, ObjectMapper mapper,
                                  ChapterOutlineComponent chapterOutline) {
        this.jdbc = jdbc;
        this.access = access;
        this.mapper = mapper;
        this.chapterOutline = chapterOutline;
    }

    // ===================== L1-06 章节测验会话化 =====================

    @Transactional
    public Map<String, Object> startQuiz(Long itemId, Authentication auth) {
        Long sid = (Long) auth.getPrincipal();
        Map<String, Object> item = jdbc.queryForList(
                "SELECT id,course_id,chapter_id,question_ids,time_limit,is_published FROM chapter_items WHERE id=?", itemId)
                .stream().findFirst().orElseThrow(() -> new BusinessException(ApiCode.NOT_FOUND, "测验不存在"));
        if (!isPublished(item.get("is_published"))) throw new BusinessException("测验未发布");
        List<Map<String, Object>> active = jdbc.queryForList(
                "SELECT * FROM chapter_quiz_sessions WHERE item_id=? AND student_id=? AND status='IN_PROGRESS' AND deadline_at>NOW()",
                itemId, sid);
        if (!active.isEmpty()) return sessionView(active.get(0), true);
        List<Long> questionIds = parseIds(item.get("question_ids"));
        if (questionIds.isEmpty()) throw new BusinessException("该测验没有题目");
        Random rnd = new Random(itemId * 1000003L + sid);
        Collections.shuffle(questionIds, rnd);
        int limit = item.get("time_limit") == null ? 0 : ((Number) item.get("time_limit")).intValue();
        LocalDateTime deadline = limit > 0 ? LocalDateTime.now().plusSeconds(limit) : LocalDateTime.now().plusHours(24);
        Integer attemptNo = jdbc.queryForObject("SELECT COALESCE(MAX(attempt_no),0)+1 FROM chapter_quiz_sessions WHERE item_id=? AND student_id=?",
                Integer.class, itemId, sid);
        final String orderJson = json(questionIds);
        final String optionOrders = json(Map.of());
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO chapter_quiz_sessions(item_id,course_id,student_id,attempt_no,started_at,deadline_at,status,question_order,option_orders,question_count) " +
                    "VALUES(?,?,?,?,NOW(),?,'IN_PROGRESS',?,?,?)", Statement.RETURN_GENERATED_KEYS);
            try {
                ps.setLong(1, itemId); ps.setLong(2, ((Number) item.get("course_id")).longValue());
                ps.setLong(3, sid); ps.setInt(4, attemptNo); ps.setTimestamp(5, Timestamp.valueOf(deadline));
                ps.setString(6, orderJson); ps.setString(7, optionOrders); ps.setInt(8, questionIds.size());
                return ps;
            } catch (SQLException e) {
                ps.close();
                throw e;
            }
        }, kh);
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM chapter_quiz_sessions WHERE id=?", kh.getKey().longValue());
        return sessionView(row, true);
    }

    public Map<String, Object> getQuizSession(Long sessionId, Authentication auth) {
        Map<String, Object> row = jdbc.queryForList("SELECT * FROM chapter_quiz_sessions WHERE id=?", sessionId)
                .stream().findFirst().orElseThrow(() -> new BusinessException(ApiCode.NOT_FOUND, "测验会话不存在"));
        if (((Number) row.get("student_id")).longValue() != (Long) auth.getPrincipal()) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权查看他人测验会话");
        }
        return sessionView(row, true);
    }

    @Transactional(noRollbackFor = BusinessException.class)
    public Map<String, Object> submitQuizSession(Long sessionId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> row = jdbc.queryForList("SELECT * FROM chapter_quiz_sessions WHERE id=?", sessionId)
                .stream().findFirst().orElseThrow(() -> new BusinessException(ApiCode.NOT_FOUND, "测验会话不存在"));
        Long sid = (Long) auth.getPrincipal();
        if (((Number) row.get("student_id")).longValue() != sid) throw new BusinessException(ApiCode.FORBIDDEN, "无权提交他人测验会话");
        if (!"IN_PROGRESS".equals(row.get("status"))) return row;
        LocalDateTime deadline = ldt(row.get("deadline_at"));
        if (LocalDateTime.now().isAfter(deadline.plusSeconds(60))) {
            jdbc.update("UPDATE chapter_quiz_sessions SET status='TIMEOUT' WHERE id=?", sessionId);
            throw new BusinessException("测验已超时，拒收提交");
        }
        Map<String, Object> answers = castMap(body.getOrDefault("answers", Map.of()));
        List<Long> order = parseIds(row.get("question_order"));
        Map<String, Map<String, Object>> questions = new LinkedHashMap<>();
        for (Long qid : order) {
            List<Map<String, Object>> q = jdbc.queryForList(
                    "SELECT id,type,content,correct_answers,score,explanation FROM questions WHERE id=?", qid);
            if (!q.isEmpty()) questions.put(String.valueOf(qid), q.get(0));
        }
        double full = 0, total = 0;
        int correct = 0;
        List<Map<String, Object>> result = new ArrayList<>();
        for (Long qid : order) {
            Map<String, Object> q = questions.get(String.valueOf(qid));
            if (q == null) continue;
            double score = q.get("score") == null ? 1 : ((Number) q.get("score")).doubleValue();
            full += score;
            boolean ok = sameAnswer(answers.get(String.valueOf(qid)), q.get("correct_answers"));
            if (ok) { correct++; total += score; }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("questionId", qid); r.put("correct", ok); r.put("correctAnswer", q.get("correct_answers"));
            r.put("explanation", q.get("explanation"));
            result.add(r);
        }
        String resultJson = json(result);
        int spent = (int) java.time.Duration.between(ldt(row.get("started_at")), LocalDateTime.now()).toSeconds();
        jdbc.update("UPDATE chapter_quiz_sessions SET status='SUBMITTED', submitted_at=NOW(), answers=?, result=?, total_score=?, full_score=?, correct_count=?, time_spent=? WHERE id=?",
                json(answers), resultJson, total, full, correct, Math.max(spent, 0), sessionId);
        jdbc.update("INSERT INTO chapter_quiz_attempts(item_id,course_id,chapter_id,student_id,attempt_no,answers,result,total_score,full_score,correct_count,question_count,time_spent,submitted_at) " +
                        "SELECT s.item_id,s.course_id,ci.chapter_id,s.student_id,s.attempt_no,?,?,?,?,?,?,?,NOW() FROM chapter_quiz_sessions s JOIN chapter_items ci ON ci.id=s.item_id WHERE s.id=?",
                json(answers), resultJson, total, full, correct, order.size(), Math.max(spent, 0), sessionId);
        return jdbc.queryForMap("SELECT * FROM chapter_quiz_sessions WHERE id=?", sessionId);
    }

    public Map<String, Object> quizStats(Long itemId, Authentication auth) {
        Map<String, Object> item = jdbc.queryForList("SELECT course_id,chapter_id,question_ids FROM chapter_items WHERE id=?", itemId)
                .stream().findFirst().orElseThrow(() -> new BusinessException("测验不存在"));
        Long courseId = ((Number) item.get("course_id")).longValue();
        access.assertCanManageCourse(courseId, auth);
        List<Map<String, Object>> submitted = jdbc.queryForList(
                "SELECT student_id,total_score,full_score,result,attempt_no FROM chapter_quiz_sessions WHERE item_id=? AND status='SUBMITTED' ORDER BY id", itemId);
        Set<Long> done = new HashSet<>();
        double sum = 0;
        String[] labels = {"0-59", "60-69", "70-79", "80-89", "90-100"};
        long[] buckets = new long[labels.length];
        Map<Long, int[]> perQuestion = new LinkedHashMap<>();
        for (Long qid : parseIds(item.get("question_ids"))) perQuestion.put(qid, new int[]{0, 0});
        for (Map<String, Object> s : submitted) {
            done.add(((Number) s.get("student_id")).longValue());
            double scoreValue = s.get("total_score") == null ? 0 : ((Number) s.get("total_score")).doubleValue();
            double fullValue = s.get("full_score") == null ? 0 : ((Number) s.get("full_score")).doubleValue();
            long pct = fullValue <= 0 ? 0 : Math.round(scoreValue * 100.0 / fullValue);
            int bucket = pct < 60 ? 0 : pct < 70 ? 1 : pct < 80 ? 2 : pct < 90 ? 3 : 4;
            buckets[bucket]++;
            sum += scoreValue;
            for (Map<String, Object> r : parseList(s.get("result"))) {
                Long qid = r.get("questionId") == null ? null : ((Number) r.get("questionId")).longValue();
                int[] c = perQuestion.get(qid);
                if (c != null) { c[1]++; if (Boolean.TRUE.equals(r.get("correct"))) c[0]++; }
            }
        }
        List<Map<String, Object>> perList = new ArrayList<>();
        perQuestion.forEach((qid, c) -> {
            Map<String, Object> statRow = new LinkedHashMap<>();
            statRow.put("questionId", qid);
            statRow.put("answered", c[1]);
            statRow.put("correct", c[0]);
            statRow.put("correctRate", c[1] == 0 ? null : Math.round(c[0] * 1000.0 / c[1]) / 1000.0);
            perList.add(statRow);
        });
        List<Map<String, Object>> enrolled = jdbc.queryForList(
                "SELECT ce.student_id,u.full_name FROM course_enrollments ce LEFT JOIN users u ON u.id=ce.student_id " +
                "WHERE ce.course_id=? AND ce.approval_status='APPROVED' AND ce.is_active=1", courseId);
        List<Map<String, Object>> missing = enrolled.stream()
                .filter(e -> !done.contains(((Number) e.get("student_id")).longValue())).toList();
        List<Map<String, Object>> distribution = new ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            Map<String, Object> bucket = new LinkedHashMap<>();
            bucket.put("label", labels[i]);
            bucket.put("count", buckets[i]);
            distribution.add(bucket);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("itemId", itemId);
        out.put("enrolledCount", enrolled.size());
        out.put("submittedCount", submitted.size());
        out.put("averageScore", submitted.isEmpty() ? null : Math.round(sum * 100 / submitted.size()) / 100.0);
        out.put("distribution", distribution);
        out.put("questions", perList);
        out.put("unsubmitted", missing);
        return out;
    }

    private Map<String, Object> sessionView(Map<String, Object> row, boolean includeQuestions) {
        Map<String, Object> out = new LinkedHashMap<>(row);
        if (includeQuestions) {
            List<Map<String, Object>> qs = new ArrayList<>();
            for (Long qid : parseIds(row.get("question_order"))) {
                List<Map<String, Object>> q = jdbc.queryForList(
                        "SELECT id,type,content,options,score FROM questions WHERE id=?", qid);
                if (!q.isEmpty()) qs.add(q.get(0));
            }
            out.put("questions", qs);
        }
        out.put("remainingSeconds", row.get("deadline_at") == null ? 0 :
                Math.max(0, java.time.Duration.between(LocalDateTime.now(), ldt(row.get("deadline_at"))).toSeconds()));
        return out;
    }

    // ===================== L2-01 掌握度门禁 =====================

    @Transactional
    public Map<String, Object> setUnlockRule(Long chapterId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> chapter = jdbc.queryForList("SELECT course_id FROM course_chapters WHERE id=?", chapterId)
                .stream().findFirst().orElseThrow(() -> new BusinessException("章节不存在"));
        access.assertCanManageCourse(((Number) chapter.get("course_id")).longValue(), auth);
        String mode = str(body.get("mode")).toUpperCase();
        if (!List.of("SEQUENTIAL", "MASTERY", "OPEN").contains(mode)) throw new BusinessException("mode 只能是 SEQUENTIAL/MASTERY/OPEN");
        Double threshold = body.get("threshold") == null ? null : ((Number) body.get("threshold")).doubleValue();
        if ("MASTERY".equals(mode) && (threshold == null || threshold < 0 || threshold > 100)) throw new BusinessException("掌握度阈值须在 0-100");
        jdbc.update("UPDATE course_chapters SET unlock_mode=?, unlock_threshold=? WHERE id=?", mode, threshold, chapterId);
        return jdbc.queryForMap("SELECT id,course_id,title,unlock_mode,unlock_threshold FROM course_chapters WHERE id=?", chapterId);
    }

    /** 与章节入口拦截共用 {@link ChapterOutlineComponent} 的同一套解锁判定（L2-01）。 */
    public Map<String, Object> chapterAccess(Long courseId, Authentication auth) {
        Long sid = (Long) auth.getPrincipal();
        return chapterOutline.chapterAccess(sid, courseId);
    }

    public Map<String, Object> exemptChapter(Long chapterId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> ch = jdbc.queryForList("SELECT course_id FROM course_chapters WHERE id=?", chapterId)
                .stream().findFirst().orElseThrow(() -> new BusinessException("章节不存在"));
        access.assertCanManageCourse(((Number) ch.get("course_id")).longValue(), auth);
        jdbc.update("INSERT INTO chapter_unlock_exemptions(chapter_id,course_id,student_id,reason,created_by) VALUES(?,?,?,?,?) " +
                        "ON DUPLICATE KEY UPDATE reason=VALUES(reason), created_by=VALUES(created_by)",
                chapterId, ch.get("course_id"), num(body.get("studentId")), str(body.get("reason")), auth.getPrincipal());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("chapterId", chapterId);
        out.put("studentId", num(body.get("studentId")));
        out.put("exempt", true);
        return out;
    }

    // ===================== L1-14 课堂活动按班统计 + 变更通知 =====================

    public Map<String, Object> updateActivityClass(String type, Long id, Map<String, Object> body, Authentication auth) {
        String table = switch (type.toLowerCase()) {
            case "signin" -> "sign_ins";
            case "vote" -> "votes";
            case "rush" -> "classroom_rush_activities";
            case "quiz" -> "classroom_quiz_activities";
            default -> throw new BusinessException("type 只能是 signin/vote/rush/quiz");
        };
        Map<String, Object> act = jdbc.queryForList("SELECT * FROM " + table + " WHERE id=?", id).stream().findFirst()
                .orElseThrow(() -> new BusinessException("活动不存在"));
        Long courseId = ((Number) act.get("course_id")).longValue();
        access.assertCanManageCourse(courseId, auth);
        Long tcId = body.containsKey("teachingClassId")
                ? num(body.get("teachingClassId"))
                : (act.get("teaching_class_id") == null ? null : ((Number) act.get("teaching_class_id")).longValue());
        if (tcId != null) {
            Integer ok = jdbc.queryForObject("SELECT COUNT(*) FROM teaching_classes WHERE id=? AND course_id=?", Integer.class, tcId, courseId);
            if (ok == null || ok == 0) throw new BusinessException("教学班不属于该课程");
        }
        boolean changed = body.containsKey("startedAt") || body.containsKey("closedAt") || body.containsKey("status");
        jdbc.update("UPDATE " + table + " SET teaching_class_id=? WHERE id=?", tcId, id);
        if (changed) {
            if ("classroom_rush_activities".equals(table)) {
                jdbc.update("UPDATE " + table + " SET status=COALESCE(?,status), closed_at=COALESCE(?,closed_at) WHERE id=?",
                        body.get("status"), body.get("closedAt"), id);
            } else {
                jdbc.update("UPDATE " + table + " SET status=COALESCE(?,status), started_at=COALESCE(?,started_at), closed_at=COALESCE(?,closed_at) WHERE id=?",
                        body.get("status"), body.get("startedAt"), body.get("closedAt"), id);
            }
            notifyClass(courseId, tcId, "课堂活动变更", "活动「" + str(act.get("title") != null ? act.get("title") : act.get("question")) + "」时间或状态已调整",
                    "/student/courses/" + courseId + "/classroom");
        }
        return jdbc.queryForMap("SELECT * FROM " + table + " WHERE id=?", id);
    }

    public Map<String, Object> activityStatsByClass(Long courseId, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        List<Map<String, Object>> classes = jdbc.queryForList("SELECT id,name FROM teaching_classes WHERE course_id=? ORDER BY id", courseId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> c : classes) {
            long tcId = ((Number) c.get("id")).longValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("teachingClassId", tcId); row.put("name", c.get("name"));
            row.put("enrolled", count("SELECT COUNT(*) FROM course_enrollments WHERE course_id=? AND teaching_class_id=? AND approval_status='APPROVED' AND is_active=1", courseId, tcId));
            row.put("signIns", activityTotal("SELECT COUNT(*) FROM sign_in_records r JOIN sign_ins s ON s.id=r.sign_in_id WHERE s.course_id=? AND s.teaching_class_id=?", courseId, tcId));
            row.put("signInPresent", activityTotal("SELECT COUNT(*) FROM sign_in_records r JOIN sign_ins s ON s.id=r.sign_in_id WHERE s.course_id=? AND s.teaching_class_id=? AND r.status IN ('SIGNED','LATE')", courseId, tcId));
            row.put("votes", activityTotal("SELECT COUNT(*) FROM vote_records r JOIN votes v ON v.id=r.vote_id WHERE v.course_id=? AND v.teaching_class_id=?", courseId, tcId));
            row.put("rushes", activityTotal("SELECT COUNT(*) FROM classroom_rush_activities WHERE course_id=? AND teaching_class_id=?", courseId, tcId));
            row.put("quizzes", activityTotal("SELECT COUNT(*) FROM classroom_quiz_activities WHERE course_id=? AND teaching_class_id=?", courseId, tcId));
            out.add(row);
        }
        return Map.of("courseId", courseId, "classes", out);
    }

    private long activityTotal(String sql, Object... args) {
        Long n = jdbc.queryForObject(sql, Long.class, args);
        return n == null ? 0 : n;
    }

    private long count(String sql, Object... args) { return activityTotal(sql, args); }

    private void notifyClass(Long courseId, Long teachingClassId, String title, String content, String actionUrl) {
        String sql = teachingClassId == null
                ? "SELECT student_id FROM course_enrollments WHERE course_id=? AND approval_status='APPROVED' AND is_active=1"
                : "SELECT student_id FROM course_enrollments WHERE course_id=? AND teaching_class_id=? AND approval_status='APPROVED' AND is_active=1";
        List<Map<String, Object>> rows = teachingClassId == null
                ? jdbc.queryForList(sql, courseId) : jdbc.queryForList(sql, courseId, teachingClassId);
        for (Map<String, Object> r : rows) {
            final long studentId = ((Number) r.get("student_id")).longValue();
            KeyHolder kh = new GeneratedKeyHolder();
            jdbc.update(con -> {
                PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO notifications(user_id,title,content,category,type,is_read,priority,action_url,related_id,related_type,created_at) VALUES(?,?,?,?,? ,0,'NORMAL',?,?,'CLASSROOM_ACTIVITY_CHANGED',NOW())",
                        Statement.RETURN_GENERATED_KEYS);
                try {
                    ps.setLong(1, studentId);
                    ps.setString(2, title);
                    ps.setString(3, content);
                    ps.setString(4, "COURSE");
                    ps.setString(5, "CLASSROOM_ACTIVITY_CHANGED");
                    ps.setString(6, actionUrl);
                    ps.setLong(7, courseId);
                    return ps;
                } catch (SQLException e) {
                    ps.close();
                    throw e;
                }
            }, kh);
            long notificationId = kh.getKey() == null ? 0L : kh.getKey().longValue();
            // 直接 JDBC 写通知也必须同步维护未读计数，否则状态行与通知表会长期漂移。
            jdbc.update("INSERT INTO notification_unread_state(user_id,unread_count,last_notification_id,updated_at) VALUES(?,1,?,NOW()) " +
                            "ON DUPLICATE KEY UPDATE unread_count=unread_count+1, last_notification_id=GREATEST(last_notification_id,?), updated_at=NOW()",
                    studentId, notificationId, notificationId);
        }
    }

    // ===================== L2-02/L2-03/L2-15 学习路径 =====================

    @Transactional
    public Map<String, Object> generatePath(Long courseId, Map<String, Object> body, Authentication auth) {
        Long sid = (Long) auth.getPrincipal();
        Integer minutes = body.get("availableMinutesPerDay") == null ? 60 : ((Number) body.get("availableMinutesPerDay")).intValue();
        if (minutes < 10 || minutes > 720) throw new BusinessException("availableMinutesPerDay 须在 10-720");
        Long targetKp = num(body.get("targetKnowledgePointId"));
        List<Map<String, Object>> kps = jdbc.queryForList("SELECT id,name,description,estimated_time FROM knowledge_points WHERE course_id=? ORDER BY order_index,id", courseId);
        if (kps.isEmpty()) throw new BusinessException("课程尚无知识点，无法生成路径");
        List<Map<String, Object>> edges = jdbc.queryForList(
                "SELECT kr.source_id,kr.target_id FROM knowledge_point_relations kr JOIN knowledge_points a ON a.id=kr.source_id " +
                "JOIN knowledge_points b ON b.id=kr.target_id WHERE a.course_id=? AND b.course_id=? AND UPPER(kr.relation_type) LIKE '%PREREQUISITE%'", courseId, courseId);
        List<Long> ordered = topoOrder(kps, edges);
        if (targetKp != null) {
            Set<Long> need = new HashSet<>();
            collectPrereqs(targetKp, edges, need);
            need.add(targetKp);
            ordered = ordered.stream().filter(need::contains).toList();
        }
        int max = Math.max(1, Math.min(ordered.size(), Math.max(1, minutes / 30)));
        List<Long> chosen = ordered.subList(0, max);
        KeyHolder kh = new GeneratedKeyHolder();
        final int finalMinutes = minutes;
        final String daily = json(buildDailyPlan(chosen, kps, minutes));
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO learning_paths(student_id,course_id,path_name,description,learning_goal,mode,available_minutes_per_day,target_knowledge_point_id,daily_tasks,status,created_at,updated_at) " +
                    "VALUES(?,?,?,?,?,'GRAPH',?,?,?,'ACTIVE',NOW(),NOW())", Statement.RETURN_GENERATED_KEYS);
            try {
                ps.setLong(1, sid); ps.setLong(2, courseId); ps.setString(3, "个性化学习路径");
                ps.setString(4, "按先修关系与每日 " + finalMinutes + " 分钟预算生成");
                ps.setString(5, str(body.get("goal"))); ps.setInt(6, finalMinutes);
                ps.setObject(7, targetKp); ps.setString(8, daily);
                return ps;
            } catch (SQLException | RuntimeException e) {
                ps.close();
                throw e;
            }
        }, kh);
        Long pathId = kh.getKey().longValue();
        Map<Long, Map<String, Object>> kpMap = new HashMap<>();
        kps.forEach(k -> kpMap.put(((Number) k.get("id")).longValue(), k));
        int idx = 0;
        for (Long kpId : chosen) {
            Map<String, Object> kp = kpMap.get(kpId);
            jdbc.update("INSERT INTO learning_path_nodes(learning_path_id,knowledge_point_id,title,description,node_type,status,order_index,estimated_time,target_type,target_id,created_at,updated_at) " +
                            "VALUES(?,?,?,?,?,? ,?,?,'KNOWLEDGE_POINT',?,NOW(),NOW())",
                    pathId, kpId, kp.get("name"), kp.get("description"), "KNOWLEDGE_POINT", "NOT_STARTED", idx++,
                    kp.get("estimated_time") == null ? 30 : kp.get("estimated_time"), kpId);
        }
        return pathDetail(pathId);
    }

    @Transactional
    public Map<String, Object> bindNodeTarget(Long nodeId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> node = jdbc.queryForList("SELECT n.*, p.student_id, p.course_id FROM learning_path_nodes n JOIN learning_paths p ON p.id=n.learning_path_id WHERE n.id=?", nodeId)
                .stream().findFirst().orElseThrow(() -> new BusinessException("路径节点不存在"));
        Long uid = (Long) auth.getPrincipal();
        if (((Number) node.get("student_id")).longValue() != uid) throw new BusinessException(ApiCode.FORBIDDEN, "无权修改他人路径");
        String type = str(body.get("targetType")).toUpperCase();
        if (!List.of("TASK", "CHAPTER_ITEM", "RESOURCE", "QUIZ").contains(type)) throw new BusinessException("非法目标类型");
        jdbc.update("UPDATE learning_path_nodes SET target_type=?, target_id=?, task_id=CASE WHEN ?='TASK' THEN ? ELSE task_id END WHERE id=?",
                type, num(body.get("targetId")), type, num(body.get("targetId")), nodeId);
        return jdbc.queryForMap("SELECT * FROM learning_path_nodes WHERE id=?", nodeId);
    }

    @Transactional
    public Map<String, Object> completeNode(Long nodeId, Authentication auth) {
        Map<String, Object> node = jdbc.queryForList("SELECT n.*, p.student_id, p.course_id, p.id path_id FROM learning_path_nodes n JOIN learning_paths p ON p.id=n.learning_path_id WHERE n.id=?", nodeId)
                .stream().findFirst().orElseThrow(() -> new BusinessException("路径节点不存在"));
        Long sid = (Long) auth.getPrincipal();
        if (((Number) node.get("student_id")).longValue() != sid) throw new BusinessException(ApiCode.FORBIDDEN, "无权完成他人路径");
        String type = str(node.get("target_type")).toUpperCase();
        Long targetId = num(node.get("target_id"));
        boolean done;
        if (targetId == null) done = false;
        else if ("TASK".equals(type)) done = exists("SELECT COUNT(*) FROM submissions WHERE task_id=? AND student_id=? AND status IN ('SUBMITTED','RESUBMITTED','GRADED')", targetId, sid)
                || exists("SELECT COUNT(*) FROM task_completions WHERE task_id=? AND student_id=? AND completed=1", targetId, sid);
        else if ("CHAPTER_ITEM".equals(type)) done = exists("SELECT COUNT(*) FROM chapter_item_progress WHERE item_id=? AND student_id=? AND completed=1", targetId, sid)
                || exists("SELECT COUNT(*) FROM chapter_quiz_sessions WHERE item_id=? AND student_id=? AND status='SUBMITTED'", targetId, sid);
        else if ("QUIZ".equals(type)) done = exists("SELECT COUNT(*) FROM chapter_quiz_sessions WHERE item_id=? AND student_id=? AND status='SUBMITTED'", targetId, sid);
        else done = exists("SELECT COUNT(*) FROM task_completions WHERE course_id=? AND student_id=? AND task_type='RESOURCE' AND completed=1 AND task_id=?", node.get("course_id"), sid, targetId);
        if (!done) throw new BusinessException("目标尚未完成，不能标记路径节点完成");
        jdbc.update("UPDATE learning_path_nodes SET status='COMPLETED', completed_at=NOW() WHERE id=?", nodeId);
        recomputePathProgress(((Number) node.get("path_id")).longValue());
        return jdbc.queryForMap("SELECT * FROM learning_path_nodes WHERE id=?", nodeId);
    }

    public Map<String, Object> pathDetail(Long pathId) {
        List<Map<String, Object>> nodes = jdbc.queryForList("SELECT * FROM learning_path_nodes WHERE learning_path_id=? ORDER BY order_index,id", pathId);
        Map<String, Object> path = jdbc.queryForMap("SELECT * FROM learning_paths WHERE id=?", pathId);
        path.put("nodes", nodes);
        return path;
    }

    public List<Map<String, Object>> myPaths(Long courseId, Authentication auth) {
        return jdbc.queryForList("SELECT * FROM learning_paths WHERE student_id=? AND course_id=? ORDER BY id DESC",
                auth.getPrincipal(), courseId);
    }

    private void recomputePathProgress(Long pathId) {
        int total = (int) count("SELECT COUNT(*) FROM learning_path_nodes WHERE learning_path_id=?", pathId);
        int done = (int) count("SELECT COUNT(*) FROM learning_path_nodes WHERE learning_path_id=? AND status='COMPLETED'", pathId);
        int rate = total == 0 ? 0 : (int) Math.round(done * 100.0 / total);
        jdbc.update("UPDATE learning_paths SET completion_rate=?, status=? WHERE id=?", rate, rate == 100 ? "COMPLETED" : "ACTIVE", pathId);
    }

    private boolean exists(String sql, Object... args) {
        try { return count(sql, args) > 0; } catch (Exception e) { log.debug("SQL 存在性检查失败", e); return false; }
    }

    private List<Long> topoOrder(List<Map<String, Object>> kps, List<Map<String, Object>> edges) {
        Map<Long, Integer> indeg = new LinkedHashMap<>();
        Map<Long, List<Long>> adj = new HashMap<>();
        for (Map<String, Object> k : kps) indeg.put(((Number) k.get("id")).longValue(), 0);
        for (Map<String, Object> e : edges) {
            long s = ((Number) e.get("source_id")).longValue(), t = ((Number) e.get("target_id")).longValue();
            if (indeg.containsKey(s) && indeg.containsKey(t) && s != t) {
                adj.computeIfAbsent(s, x -> new ArrayList<>()).add(t);
                indeg.put(t, indeg.get(t) + 1);
            }
        }
        Deque<Long> q = new ArrayDeque<>();
        indeg.forEach((id, d) -> { if (d == 0) q.add(id); });
        List<Long> out = new ArrayList<>();
        while (!q.isEmpty()) {
            Long cur = q.poll(); out.add(cur);
            for (Long nx : adj.getOrDefault(cur, List.of())) {
                int d = indeg.get(nx) - 1; indeg.put(nx, d); if (d == 0) q.add(nx);
            }
        }
        for (Long id : indeg.keySet()) if (!out.contains(id)) out.add(id);
        return out;
    }

    private void collectPrereqs(Long target, List<Map<String, Object>> edges, Set<Long> acc) {
        for (Map<String, Object> e : edges) {
            long s = ((Number) e.get("source_id")).longValue(), t = ((Number) e.get("target_id")).longValue();
            if (t == target && acc.add(s)) collectPrereqs(s, edges, acc);
        }
    }

    private List<Map<String, Object>> buildDailyPlan(List<Long> chosen, List<Map<String, Object>> kps, int minutes) {
        Map<Long, Map<String, Object>> map = new HashMap<>();
        kps.forEach(k -> map.put(((Number) k.get("id")).longValue(), k));
        List<Map<String, Object>> days = new ArrayList<>();
        for (int d = 0; d < 7 && d < chosen.size(); d++) {
            Map<String, Object> kp = map.get(chosen.get(d));
            Map<String, Object> day = new LinkedHashMap<>();
            day.put("day", d + 1); day.put("date", LocalDateTime.now().plusDays(d).toLocalDate().toString());
            day.put("minutes", Math.min(minutes, 60));
            day.put("tasks", List.of(Map.of("type", "LEARN", "knowledgePointId", chosen.get(d), "title", kp.get("name"))));
            days.add(day);
        }
        return days;
    }

    // ===================== L2-08 自动掌握度 =====================

    @Transactional
    public Map<String, Object> recordMastery(Long courseId, Long kpId, Long studentId, boolean correct, int threshold) {
        Map<String, Object> cur = jdbc.queryForList("SELECT * FROM student_mastery WHERE course_id=? AND knowledge_point_id=? AND student_id=?",
                courseId, kpId, studentId).stream().findFirst().orElse(null);
        int consecutive = correct ? (cur == null ? 1 : ((Number) cur.get("consecutive_correct")).intValue() + 1) : 0;
        String status = correct && consecutive >= threshold ? "MASTERED" : "TO_CONSOLIDATE";
        if (cur == null) {
            jdbc.update("INSERT INTO student_mastery(student_id,course_id,knowledge_point_id,consecutive_correct,status) VALUES(?,?,?,?,?)",
                    studentId, courseId, kpId, consecutive, status);
        } else {
            jdbc.update("UPDATE student_mastery SET consecutive_correct=?, status=? WHERE id=?", consecutive, status, cur.get("id"));
        }
        return Map.of("knowledgePointId", kpId, "consecutiveCorrect", consecutive, "status", status);
    }

    // ===================== helpers =====================

    private List<Long> parseIds(Object val) {
        List<Long> ids = new ArrayList<>();
        if (val == null) return ids;
        String s = String.valueOf(val).trim();
        if (s.startsWith("[")) {
            try {
                for (Object o : mapper.readValue(s, List.class)) if (o != null) ids.add(((Number) o).longValue());
                return ids;
            } catch (Exception e) { log.debug("题目 ID JSON 解析失败，回退分隔符解析", e); }
        }
        if (s.contains(",")) {
            for (String p : s.replace("[", "").replace("]", "").replace("\"", "").split(",")) {
                if (!p.isBlank()) try { ids.add(Long.parseLong(p.trim())); } catch (NumberFormatException e) { log.debug("忽略非法数字片段", e); }
            }
        } else if (!s.isBlank()) {
            try { ids.add(Long.parseLong(s.replace("\"", ""))); } catch (NumberFormatException e) { log.debug("忽略非法数字片段", e); }
        }
        return ids;
    }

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
    private Map<String, Object> castMap(Object o) {
        if (o instanceof Map<?, ?> m) return (Map<String, Object>) m;
        return Map.of();
    }

    private List<Map<String, Object>> parseList(Object json) {
        if (json == null) return List.of();
        try { return mapper.readValue(String.valueOf(json), new TypeReference<List<Map<String, Object>>>() {}); }
        catch (Exception e) { log.debug("JSON 解析失败，返回空列表", e); return List.of(); }
    }

    private String json(Object value) {
        try { return mapper.writeValueAsString(value); } catch (Exception e) { log.debug("JSON 序列化失败", e); return "{}"; }
    }

    private boolean isPublished(Object v) {
        return v != null && (Boolean.TRUE.equals(v) || (v instanceof Number n && n.intValue() != 0)
                || "1".equals(String.valueOf(v)) || "true".equalsIgnoreCase(String.valueOf(v)));
    }

    private String str(Object o) { return o == null ? "" : String.valueOf(o); }
    private Long num(Object o) { return o == null ? null : ((Number) o).longValue(); }

    private static LocalDateTime ldt(Object o) {
        if (o == null) return null;
        if (o instanceof LocalDateTime l) return l;
        if (o instanceof java.sql.Timestamp t) return t.toLocalDateTime();
        if (o instanceof java.sql.Date d) return d.toLocalDate().atStartOfDay();
        String text = String.valueOf(o);
        return LocalDateTime.parse(text.contains("T") ? text : text.replace(' ', 'T'));
    }
}
