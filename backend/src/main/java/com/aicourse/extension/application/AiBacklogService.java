package com.aicourse.extension.application;

import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.model.TeacherQuestionVO;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class AiBacklogService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AiBacklogService.class);

    private final JdbcTemplate jdbc;
    private final CourseAccessControl access;
    private final ObjectMapper mapper;
    private final QuestionService questionService;
    private final LearningBacklogService learning;

    public AiBacklogService(JdbcTemplate jdbc, CourseAccessControl access, ObjectMapper mapper,
                            QuestionService questionService, LearningBacklogService learning) {
        this.jdbc = jdbc;
        this.access = access;
        this.mapper = mapper;
        this.questionService = questionService;
        this.learning = learning;
    }

    // ===================== L2-04 图谱约束问答 =====================

    public Map<String, Object> graphConstrainedQa(Long courseId, Map<String, Object> body, Authentication auth) {
        String question = str(body.get("question")).trim();
        if (question.isBlank()) throw new BusinessException("question 不能为空");
        List<Map<String, Object>> matched = jdbc.queryForList(
                "SELECT id,name,description FROM knowledge_points WHERE course_id=? AND name IS NOT NULL AND name<>'' AND ? LIKE CONCAT('%',name,'%') ORDER BY CHAR_LENGTH(name) DESC LIMIT 8",
                courseId, question);
        if (matched.isEmpty()) {
            return Map.of("refused", true, "reason", "课程知识图谱中未定位到相关知识点，按拒答策略不生成无依据答案",
                    "location", List.of(), "relations", List.of(), "sources", List.of());
        }
        Set<Long> ids = new HashSet<>();
        matched.forEach(m -> ids.add(((Number) m.get("id")).longValue()));
        List<Map<String, Object>> relations = new ArrayList<>();
        Set<Long> frontier = new HashSet<>(ids);
        for (int hop = 0; hop < 2; hop++) {
            Set<Long> next = new HashSet<>();
            for (Long id : frontier) {
                for (Map<String, Object> rel : jdbc.queryForList(
                        "SELECT kr.source_id,kr.target_id,kr.relation_type,a.name source_name,b.name target_name " +
                        "FROM knowledge_point_relations kr JOIN knowledge_points a ON a.id=kr.source_id JOIN knowledge_points b ON b.id=kr.target_id " +
                        "WHERE (kr.source_id=? OR kr.target_id=?) AND (a.course_id=? OR b.course_id=?)",
                        id, id, courseId, courseId)) {
                    if (relations.stream().noneMatch(r -> String.valueOf(r.get("source_id")).equals(String.valueOf(rel.get("source_id")))
                            && String.valueOf(r.get("target_id")).equals(String.valueOf(rel.get("target_id")))
                            && String.valueOf(r.get("relation_type")).equals(String.valueOf(rel.get("relation_type"))))) {
                        relations.add(rel);
                        long s = ((Number) rel.get("source_id")).longValue(), t = ((Number) rel.get("target_id")).longValue();
                        if (ids.add(s)) next.add(s);
                        if (ids.add(t)) next.add(t);
                    }
                }
            }
            frontier = next;
            if (frontier.isEmpty()) break;
        }
        List<String> sources = new ArrayList<>();
        StringBuilder answer = new StringBuilder();
        for (Map<String, Object> m : matched) {
            sources.add("知识点:" + m.get("name"));
            answer.append("【定位】").append(m.get("name")).append("：").append(str(m.get("description"))).append('\n');
        }
        for (Map<String, Object> r : relations) {
            answer.append("【关系】").append(r.get("source_name")).append(' ').append(r.get("relation_type"))
                    .append(" → ").append(r.get("target_name")).append('\n');
        }
        // 原文 chunk 存在时补充来源；无 chunk 时只答图谱结构关系。
        List<Map<String, Object>> chunks = jdbc.queryForList(
                "SELECT title,LEFT(COALESCE(content,''),120) snippet FROM textbook_chapters WHERE course_id=? AND (" +
                "? LIKE CONCAT('%',title,'%') OR content LIKE CONCAT('%',?,'%')) LIMIT 3", courseId, question, matched.get(0).get("name"));
        for (Map<String, Object> c : chunks) {
            sources.add("教材:" + c.get("title"));
            answer.append("【原文】").append(c.get("title")).append("：").append(c.get("snippet")).append('\n');
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("refused", false);
        out.put("graphConstrained", true);
        out.put("location", matched.stream().map(m -> Map.of("id", m.get("id"), "name", m.get("name"))).toList());
        out.put("relations", relations);
        out.put("answer", answer.toString());
        out.put("sources", sources);
        out.put("hasChunk", !chunks.isEmpty());
        return out;
    }

    // ===================== L2-06 AI 出题覆盖/难度/去重 =====================

    @Transactional
    public Map<String, Object> constrainedGenerate(Long courseId, Map<String, Object> body, Authentication auth) {
        access.assertCanManageCourse(courseId, auth);
        List<String> points = body.get("knowledgePoints") instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of();
        if (points.isEmpty()) throw new BusinessException("knowledgePoints 不能为空");
        String type = body.get("type") == null ? "SINGLE_CHOICE" : str(body.get("type"));
        String difficulty = body.get("difficulty") == null ? "MEDIUM" : str(body.get("difficulty")).toUpperCase();
        int perPoint = body.get("countPerPoint") == null ? 1 : ((Number) body.get("countPerPoint")).intValue();
        if (perPoint < 1 || perPoint > 5) throw new BusinessException("countPerPoint 须在 1-5");
        Set<String> existing = new HashSet<>();
        jdbc.queryForList("SELECT content FROM questions WHERE course_id=?", courseId).forEach(q -> existing.add(normalize(str(q.get("content")))));
        List<TeacherQuestionVO> saved = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        int covered = 0;
        for (String point : points) {
            int pointSaved = 0;
            for (int i = 0; i < perPoint; i++) {
                Question q = questionService.generateByAI(courseId, type, difficulty, point);
                if (q == null || q.getContent() == null || q.getContent().isBlank()) continue;
                String norm = normalize(q.getContent());
                if (!existing.add(norm)) { skipped.add("重复：" + point); continue; }
                jdbc.update("UPDATE questions SET created_by=?, review_status='DRAFT', knowledge_points=?, difficulty=? WHERE id=?",
                        auth.getPrincipal(), json(List.of(point)), difficulty, q.getId());
                saved.add(TeacherQuestionVO.from(q));
                pointSaved++;
            }
            if (pointSaved > 0) covered++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("requestedPoints", points.size()); out.put("coveredPoints", covered);
        out.put("coverageRate", points.isEmpty() ? 0 : Math.round(covered * 100.0 / points.size()) / 100.0);
        out.put("saved", saved.size()); out.put("duplicatesSkipped", skipped.size());
        out.put("difficulty", difficulty); out.put("requiresTeacherAdoption", true);
        out.put("questions", saved);
        return out;
    }

    // ===================== L2-07 批改逐题证据 + 批量采纳 =====================

    @Transactional
    public Map<String, Object> buildGradingSuggestions(Long submissionId, Authentication auth) {
        Map<String, Object> sub = jdbc.queryForList(
                "SELECT s.id,s.task_id,s.student_id,s.content,t.course_id,t.max_score,t.description,t.requirements " +
                "FROM submissions s JOIN tasks t ON t.id=s.task_id WHERE s.id=?", submissionId)
                .stream().findFirst().orElseThrow(() -> new BusinessException("提交不存在"));
        access.assertCanManageCourse(((Number) sub.get("course_id")).longValue(), auth);
        String content = str(sub.get("content"));
        jdbc.update("DELETE FROM question_grading_suggestions WHERE submission_id=? AND status='PENDING'", submissionId);
        List<String> sentences = new ArrayList<>();
        for (String s : content.split("[。！？!?\\n]")) if (s.trim().length() >= 6) sentences.add(s.trim());
        double maxScore = sub.get("max_score") == null ? 100 : ((Number) sub.get("max_score")).doubleValue();
        if (content.trim().length() < 30) {
            jdbc.update("INSERT INTO question_grading_suggestions(task_id,submission_id,student_id,max_score,reason,evidence_quotes,flagged,flag_reason) VALUES(?,?,?,?,?,?,1,?)",
                    sub.get("task_id"), submissionId, sub.get("student_id"), maxScore, "学生作答不足 30 字，信息不足，建议教师人工复核",
                    json(List.of()), "信息不足");
            return Map.of("submissionId", submissionId, "suggestions", 1, "insufficient", true);
        }
        String requirement = str(sub.get("requirements")) + " " + str(sub.get("description"));
        List<String> keywords = new ArrayList<>();
        for (String s : sentences) keywords.add(normalize(s));
        int count = 0;
        // 按段落/句子生成逐题建议，每条理由引用学生原文 >=6 字
        for (String sentence : sentences.subList(0, Math.min(5, sentences.size()))) {
            int overlap = overlapCount(sentence, requirement);
            double suggested = Math.min(maxScore, Math.round(maxScore * Math.min(1.0, 0.4 + overlap * 0.1) * 100) / 100.0);
            jdbc.update("INSERT INTO question_grading_suggestions(task_id,submission_id,student_id,suggested_score,max_score,reason,evidence_quotes) VALUES(?,?,?,?,?,?,?)",
                    sub.get("task_id"), submissionId, sub.get("student_id"), suggested, maxScore,
                    "建议分依据该句要点覆盖度生成，需教师确认：「" + sentence + "」", json(List.of(sentence)));
            count++;
        }
        return Map.of("submissionId", submissionId, "suggestions", count, "insufficient", false,
                "note", "建议分与证据引文待教师逐条采纳，不自动覆盖成绩");
    }

    public List<Map<String, Object>> listGradingSuggestions(Long submissionId, Authentication auth) {
        Map<String, Object> sub = jdbc.queryForList("SELECT s.task_id,t.course_id FROM submissions s JOIN tasks t ON t.id=s.task_id WHERE s.id=?", submissionId)
                .stream().findFirst().orElseThrow(() -> new BusinessException("提交不存在"));
        access.assertCanManageCourse(((Number) sub.get("course_id")).longValue(), auth);
        return jdbc.queryForList("SELECT * FROM question_grading_suggestions WHERE submission_id=? ORDER BY id", submissionId);
    }

    @Transactional
    public Map<String, Object> batchAdoptSuggestions(Long submissionId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> sub = jdbc.queryForList("SELECT s.task_id,s.student_id,t.course_id FROM submissions s JOIN tasks t ON t.id=s.task_id WHERE s.id=?", submissionId)
                .stream().findFirst().orElseThrow(() -> new BusinessException("提交不存在"));
        access.assertCanManageCourse(((Number) sub.get("course_id")).longValue(), auth);
        List<Long> ids = body.get("suggestionIds") instanceof List<?> l ? l.stream().map(o -> ((Number) o).longValue()).toList() : List.of();
        if (ids.isEmpty()) throw new BusinessException("suggestionIds 不能为空");
        double total = 0; int adopted = 0; StringBuilder feedback = new StringBuilder();
        for (Long id : ids) {
            Map<String, Object> sug = jdbc.queryForList("SELECT * FROM question_grading_suggestions WHERE id=? AND submission_id=?", id, submissionId)
                    .stream().findFirst().orElse(null);
            if (sug == null) continue;
            jdbc.update("UPDATE question_grading_suggestions SET status='ACCEPTED', reviewed_by=?, reviewed_at=NOW() WHERE id=?", auth.getPrincipal(), id);
            total += sug.get("suggested_score") == null ? 0 : ((Number) sug.get("suggested_score")).doubleValue();
            adopted++;
            if (feedback.length() > 0) feedback.append('\n');
            feedback.append(str(sug.get("reason")));
        }
        if (adopted == 0) throw new BusinessException("没有可采纳的建议");
        double finalScore = Math.round(total / adopted * 100) / 100.0;
        jdbc.update("UPDATE submissions SET score=?, feedback=?, status='GRADED', graded_at=NOW(), grader_id=? WHERE id=?", finalScore, feedback.toString(), auth.getPrincipal(), submissionId);
        jdbc.update("INSERT INTO operation_logs(user_id,username,module,action,target,target_id,created_at) VALUES(?,?,'ASSESSMENT','AI_GRADING_BATCH_ADOPT','SUBMISSION',?,NOW())",
                auth.getPrincipal(), str(auth.getName()), submissionId);
        return Map.of("submissionId", submissionId, "adopted", adopted, "score", finalScore);
    }

    // ===================== L2-08 错题变式 + 自动掌握 =====================

    @Transactional
    public Map<String, Object> generateVariant(Long questionId, Authentication auth) {
        Map<String, Object> q = jdbc.queryForList("SELECT * FROM questions WHERE id=?", questionId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("源题不存在"));
        access.assertCanManageCourse(((Number) q.get("course_id")).longValue(), auth);
        String original = str(q.get("content"));
        String variantContent = "【变式】" + rotateScenario(original);
        Integer dup = jdbc.queryForObject("SELECT COUNT(*) FROM questions WHERE course_id=? AND content=?", Integer.class, q.get("course_id"), variantContent);
        if (dup != null && dup > 0) variantContent = variantContent + "（" + System.currentTimeMillis() % 1000 + "）";
        final String content = variantContent;
        jdbc.update("INSERT INTO questions(course_id,type,content,options,correct_answers,difficulty,score,knowledge_points,explanation,created_by,is_active,review_status,source_question_id,created_at,updated_at) " +
                        "VALUES(?,?,?,?,?,?,?,?,?,?,1,'DRAFT',?,NOW(),NOW())",
                q.get("course_id"), q.get("type"), content, q.get("options"), q.get("correct_answers"),
                q.get("difficulty"), q.get("score"), q.get("knowledge_points"), "由题目 " + questionId + " 生成的同点变式", auth.getPrincipal(), questionId);
        Long variantId = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("INSERT INTO question_variants(source_question_id,variant_question_id,course_id,knowledge_point,created_by) VALUES(?,?,?,?,?)",
                questionId, variantId, q.get("course_id"), q.get("knowledge_points"), auth.getPrincipal());
        return jdbc.queryForMap("SELECT * FROM questions WHERE id=?", variantId);
    }

    @Transactional
    public Map<String, Object> submitVariantAttempt(Long variantId, Map<String, Object> body, Authentication auth) {
        Map<String, Object> q = jdbc.queryForList("SELECT * FROM questions WHERE id=?", variantId).stream().findFirst()
                .orElseThrow(() -> new BusinessException("变式题不存在"));
        String given = str(body.get("answer"));
        boolean correct = given != null && given.equalsIgnoreCase(str(q.get("correct_answers")).replace("[", "").replace("]", "").replace("\"", "").trim());
        Long sid = (Long) auth.getPrincipal();
        Long courseId = ((Number) q.get("course_id")).longValue();
        Long kpId = null;
        if (body.get("knowledgePointName") != null && !str(body.get("knowledgePointName")).isBlank()) {
            kpId = jdbc.queryForList("SELECT id FROM knowledge_points WHERE course_id=? AND name=? LIMIT 1", courseId, str(body.get("knowledgePointName")))
                    .stream().map(m -> ((Number) m.get("id")).longValue()).findFirst().orElse(null);
        }
        if (kpId == null && body.get("knowledgePointId") != null) {
            kpId = ((Number) body.get("knowledgePointId")).longValue();
        }
        if (kpId == null) {
            kpId = jdbc.queryForList("SELECT id FROM knowledge_points WHERE course_id=? ORDER BY id LIMIT 1", courseId).stream()
                    .map(m -> ((Number) m.get("id")).longValue()).findFirst().orElse(null);
        }
        int threshold = body.get("threshold") == null ? 3 : ((Number) body.get("threshold")).intValue();
        Map<String, Object> mastery = kpId == null ? Map.of("status", "NO_KNOWLEDGE_POINT")
                : learning.recordMastery(courseId, kpId, sid, correct, threshold);
        return Map.of("variantId", variantId, "correct", correct, "mastery", mastery);
    }

    
    private String rotateScenario(String content) {
        if (content.contains("TCP")) return content.replace("TCP", "UDP").replace("连接", "数据报").replace("可靠", "尽力而为");
        if (content.contains("路由器")) return content.replace("路由器", "交换机");
        return "更换情境与问法：" + content.replace("是", "通常表现为").replace("不正确", "正确");
    }

    // ===================== helpers =====================

    private int overlapCount(String sentence, String requirement) {
        int n = 0;
        String normReq = normalize(requirement);
        for (int i = 0; i + 2 <= sentence.length(); i++) {
            if (normReq.contains(sentence.substring(i, i + 2))) n++;
        }
        return Math.min(n, 5);
    }
    private String normalize(String s) { return s == null ? "" : s.replaceAll("[\\s\\p{Punct}，。；：！？、“”（）]", "").toLowerCase(); }
    private String json(Object v) { try { return mapper.writeValueAsString(v); } catch (Exception e) { log.debug("JSON 序列化失败", e); return "[]"; } }
    private String str(Object o) { return o == null ? "" : String.valueOf(o); }
}