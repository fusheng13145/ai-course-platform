package com.aicourse.assessment.domain.exam;

import com.aicourse.assessment.model.constant.ExamSessionStatus;
import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamQuestion;
import com.aicourse.assessment.model.ExamSession;
import com.aicourse.assessment.model.Question;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.assessment.infrastructure.ExamSessionMapper;
import com.aicourse.assessment.domain.ExamPaperService;
import com.aicourse.assessment.domain.ExamQuestionService;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.enrollment.domain.TeachingClassSnapshotResolver;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 考试会话生命周期组件：开始 / 自动保存 / 提交 / 强制交卷 / 超时收卷 / 剩余时间 / 最新会话。
 * <p>拆分自原 ExamSessionServiceImpl（2026-08-29），组件持有 ExamSessionMapper 直接落库。</p>
 */
@Slf4j
@Component
public class ExamSessionLifecycleComponent {

    private final ExamPaperService examPaperService;
    private final ExamSessionMapper examSessionMapper;
    private final TeachingClassSnapshotResolver teachingClassSnapshotResolver;
    private final ObjectMapper objectMapper;
    private final ExamQuestionService examQuestionService;
    private final QuestionService questionService;
    private final ExamSessionShuffleComponent shuffleComponent;

    public ExamSessionLifecycleComponent(ExamPaperService examPaperService,
                                         ExamSessionMapper examSessionMapper,
                                         TeachingClassSnapshotResolver teachingClassSnapshotResolver,
                                         ObjectMapper objectMapper) {
        // 兼容旧测试构造：乱序依赖缺省时退化为「不生成乱序方案」，既有开考行为不变
        this(examPaperService, examSessionMapper, teachingClassSnapshotResolver, objectMapper,
                null, null, null);
    }

    @Autowired
    public ExamSessionLifecycleComponent(ExamPaperService examPaperService,
                                         ExamSessionMapper examSessionMapper,
                                         TeachingClassSnapshotResolver teachingClassSnapshotResolver,
                                         ObjectMapper objectMapper,
                                         ExamQuestionService examQuestionService,
                                         QuestionService questionService,
                                         ExamSessionShuffleComponent shuffleComponent) {
        this.examPaperService = examPaperService;
        this.examSessionMapper = examSessionMapper;
        this.teachingClassSnapshotResolver = teachingClassSnapshotResolver;
        this.objectMapper = objectMapper;
        this.examQuestionService = examQuestionService;
        this.questionService = questionService;
        this.shuffleComponent = shuffleComponent;
    }

    /**
     * 开始考试（含规则校验：时间窗口、尝试次数限制）
     */
    public ExamSession startExam(Long examPaperId, Long studentId, String ipAddress, String userAgent) {
        // 检查试卷是否存在且已发布
        ExamPaper examPaper = examPaperService.getById(examPaperId);
        if (examPaper == null) {
            throw new BusinessException("试卷不存在");
        }
        if (!"PUBLISHED".equals(examPaper.getStatus())) {
            throw new BusinessException("试卷尚未发布，无法开始考试");
        }

        // 检查时间窗口
        LocalDateTime now = LocalDateTime.now();
        if (examPaper.getStartTime() != null && now.isBefore(examPaper.getStartTime())) {
            throw new BusinessException("考试尚未开始");
        }
        if (examPaper.getEndTime() != null && now.isAfter(examPaper.getEndTime())) {
            throw new BusinessException("考试已结束");
        }
        // L1-03：入场截止（开考后 N 分钟），截止后拒绝新开会话
        Integer entryDeadline = examPaper.getEntryDeadlineMinutes();
        if (entryDeadline != null && entryDeadline > 0 && examPaper.getStartTime() != null
                && now.isAfter(examPaper.getStartTime().plusMinutes(entryDeadline))) {
            throw new BusinessException(com.aicourse.shared.web.ApiCode.FORBIDDEN, "已超过入场截止时间");
        }

        // R2：不再对试卷行加 FOR UPDATE。原整卷锁让同一试卷的所有学生开考串行化，
        // 把「同学生双击」的冲突成本转嫁成全场排队。并发正确性改由数据库唯一键
        // uk_exam_sessions_student_paper_attempt(student_id, exam_paper_id, attempt_number) 兜底。

        // 检查尝试次数限制
        Integer maxAttempts = examPaper.getMaxAttempts();
        if (maxAttempts != null && maxAttempts > 0) {
            LambdaQueryWrapper<ExamSession> countWrapper = new LambdaQueryWrapper<ExamSession>()
                    .eq(ExamSession::getExamPaperId, examPaperId)
                    .eq(ExamSession::getStudentId, studentId)
                    .in(ExamSession::getStatus, ExamSessionStatus.STARTED, ExamSessionStatus.SUBMITTED, ExamSessionStatus.GRADED, ExamSessionStatus.TIMEOUT);
            long existingAttempts = examSessionMapper.selectCount(countWrapper);
            if (existingAttempts >= maxAttempts) {
                throw new BusinessException("已达到最大尝试次数限制（" + maxAttempts + "次）");
            }
        }

        // 检查是否有正在进行的考试
        LambdaQueryWrapper<ExamSession> activeWrapper = new LambdaQueryWrapper<ExamSession>()
                .eq(ExamSession::getExamPaperId, examPaperId)
                .eq(ExamSession::getStudentId, studentId)
                .eq(ExamSession::getStatus, ExamSessionStatus.STARTED);
        ExamSession activeSession = examSessionMapper.selectOne(activeWrapper, false);
        if (activeSession != null) {
            throw new BusinessException("您有正在进行的考试，请先完成或结束当前考试");
        }

        // 创建新的考试会话
        int attemptNumber = examSessionMapper.selectCount(new LambdaQueryWrapper<ExamSession>()
                .eq(ExamSession::getExamPaperId, examPaperId)
                .eq(ExamSession::getStudentId, studentId)).intValue() + 1;

        ExamSession session = new ExamSession();
        session.setExamPaperId(examPaperId);
        session.setStudentId(studentId);
        // WP7 快照：开考即归属当时的教学班，转班后历史会话不漂移
        session.setTeachingClassId(
                teachingClassSnapshotResolver.resolveTeachingClassId(studentId, examPaper.getCourseId()));
        session.setStatus(ExamSessionStatus.STARTED);
        session.setStartTime(LocalDateTime.now());
        session.setAttemptNumber(attemptNumber);
        session.setIpAddress(ipAddress);
        session.setUserAgent(userAgent);
        // W-07：按试卷开关生成并固化乱序方案，出卷与判分此后都只读会话里这两段 JSON。
        // 依赖缺失（旧测试构造）或题目为空时保持 null——出卷按原序、判分按原题字母，行为与历史一致。
        applyShufflePlan(session, examPaper);
        try {
            examSessionMapper.insert(session);
        } catch (DuplicateKeyException e) {
            // 双击/并发开考：另一请求已用同一 attempt_number 落库。
            // 若对方会话仍在进行，直接返回该会话（幂等）；否则说明并发窗口已变化，要求重试。
            ExamSession concurrent = examSessionMapper.selectOne(activeWrapper, false);
            if (concurrent != null) {
                log.warn("并发开考命中唯一键，返回已存在的进行中会话: paperId={}, studentId={}, sessionId={}",
                        examPaperId, studentId, concurrent.getId());
                return concurrent;
            }
            log.warn("并发开考命中唯一键且未找到进行中会话: paperId={}, studentId={}", examPaperId, studentId);
            throw new BusinessException("开考请求冲突，请重试");
        }

        return session;
    }

    /**
     * 自动保存作答答案
     */
    public void autoSaveAnswers(Long sessionId, Map<String, Object> answers) {
        ExamSession session = examSessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BusinessException("考试会话不存在");
        }
        if (!ExamSessionStatus.STARTED.equals(session.getStatus())) {
            throw new BusinessException("当前考试状态不允许保存答案");
        }

        // 修复 A-01 #1：改为定向 CAS 更新——只 set 答案与更新时间，且 WHERE 限定 status=STARTED。
        // 原实现「读整实体 → updateById 全字段回写」，与学生交卷（STARTED→SUBMITTED）并发时
        // 会用本地快照把已结束会话复活回 STARTED，答案/提交时间一并被旧值覆盖。
        // 影响行数为 0 说明并发窗口内会话已流转，按既有 API 契约抛业务异常（返回形状不变）。
        LambdaUpdateWrapper<ExamSession> updateWrapper = new LambdaUpdateWrapper<ExamSession>()
                .eq(ExamSession::getId, sessionId)
                .eq(ExamSession::getStatus, ExamSessionStatus.STARTED)
                .set(ExamSession::getAnswers, mapToJson(answers))
                .set(ExamSession::getUpdatedAt, LocalDateTime.now());
        if (examSessionMapper.update(null, updateWrapper) == 0) {
            throw new BusinessException("考试已结束，无法保存答案");
        }
    }

    /**
     * 提交试卷（含防重复提交）
     */
    public ExamSession submitExam(Long sessionId, Map<String, Object> answers) {
        log.info("提交考试会话");

        ExamSession session = examSessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BusinessException("考试会话不存在");
        }

        // 防止时钟回调导致时间倒退
        LocalDateTime now = LocalDateTime.now();

        // 原子更新：仅当状态为 STARTED 时才允许提交（消除 TOCTOU 竞态）
        LambdaUpdateWrapper<ExamSession> updateWrapper = new LambdaUpdateWrapper<ExamSession>()
                .eq(ExamSession::getId, sessionId)
                .eq(ExamSession::getStatus, ExamSessionStatus.STARTED)
                .set(ExamSession::getAnswers, mapToJson(answers))
                .set(ExamSession::getTimeSpent, elapsedSeconds(session, now))
                .set(ExamSession::getStatus, ExamSessionStatus.SUBMITTED)
                .set(ExamSession::getSubmitTime, now);
        boolean updated = examSessionMapper.update(null, updateWrapper) > 0;
        if (!updated) {
            throw new BusinessException("该试卷已提交或已结束，无法重复提交");
        }

        // 重新读取最新状态返回
        return examSessionMapper.selectById(sessionId);
    }

    /**
     * 强制交卷（管理员操作）
     */
    public ExamSession forceSubmit(Long sessionId) {
        ExamSession session = examSessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BusinessException("考试会话不存在");
        }
        if (ExamSessionStatus.SUBMITTED.equals(session.getStatus()) || ExamSessionStatus.GRADED.equals(session.getStatus())) {
            throw new BusinessException("该试卷已经提交，无需强制交卷");
        }

        // 修复 A-01 #2：CAS 更新 STARTED → FORCE_SUBMITTED，不再整实体 updateById。
        // 原实现会把本地快照（含覆盖前的 answers/timeSpent）整行回写，与学生提交并发时
        // 会抹掉学生刚交的答案；CAS 失败（0 行）即并发窗口内状态已流转，不得覆盖，
        // 记 warn 后返回当前真实状态，由调用方自行呈现。
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<ExamSession> updateWrapper = new LambdaUpdateWrapper<ExamSession>()
                .eq(ExamSession::getId, sessionId)
                .eq(ExamSession::getStatus, ExamSessionStatus.STARTED)
                .set(ExamSession::getStatus, ExamSessionStatus.FORCE_SUBMITTED)
                .set(ExamSession::getSubmitTime, now)
                .set(ExamSession::getTimeSpent, elapsedSeconds(session, now));
        int updated = examSessionMapper.update(null, updateWrapper);
        if (updated == 0) {
            log.warn("强制交卷未生效：会话已在并发中流转（提交/强交/超时收卷），保留最新落库状态: sessionId={}", sessionId);
        }
        return examSessionMapper.selectById(sessionId);
    }

    /**
     * 获取考试剩余时间(秒)
     */
    public Long getRemainingTime(Long sessionId) {
        ExamSession session = examSessionMapper.selectById(sessionId);
        if (session == null) {
            throw new BusinessException("考试会话不存在");
        }
        if (!ExamSessionStatus.STARTED.equals(session.getStatus())) {
            return 0L;
        }

        ExamPaper paper = examPaperService.getById(session.getExamPaperId());
        if (paper == null) {
            return 0L;
        }

        LocalDateTime now = LocalDateTime.now();
        Long remainingSeconds = null;

        // 基于考试时长计算
        if (paper.getDuration() != null && paper.getDuration() > 0) {
            long elapsed = ChronoUnit.SECONDS.between(session.getStartTime(), now);
            long durationSeconds = paper.getDuration() * 60L;
            remainingSeconds = Math.max(0, durationSeconds - elapsed);
        }

        // 基于考试结束时间计算
        if (paper.getEndTime() != null) {
            long endRemaining = ChronoUnit.SECONDS.between(now, paper.getEndTime());
            if (remainingSeconds == null) {
                remainingSeconds = Math.max(0, endRemaining);
            } else {
                remainingSeconds = Math.min(remainingSeconds, Math.max(0, endRemaining));
            }
        }

        return remainingSeconds != null ? remainingSeconds : 0L;
    }

    /**
     * 获取学生某试卷的最新会话
     */
    public ExamSession getLatestSession(Long examPaperId, Long studentId) {
        LambdaQueryWrapper<ExamSession> wrapper = new LambdaQueryWrapper<ExamSession>()
                .eq(ExamSession::getExamPaperId, examPaperId)
                .eq(ExamSession::getStudentId, studentId)
                .orderByDesc(ExamSession::getCreatedAt)
                .last("LIMIT 1");
        return examSessionMapper.selectOne(wrapper, false);
    }

    /**
     * 超时收卷（只流转状态与提交时间，保留学生已保存的 answers）。
     * 修复 P0-2：不得覆盖 answers 为空，也不得清空作答内容。
     */
    public void timeoutSubmit(Long sessionId) {
        ExamSession session = examSessionMapper.selectById(sessionId);
        if (session == null || !ExamSessionStatus.STARTED.equals(session.getStatus())) return;

        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<ExamSession> updateWrapper = new LambdaUpdateWrapper<ExamSession>()
                .eq(ExamSession::getId, sessionId)
                .eq(ExamSession::getStatus, ExamSessionStatus.STARTED)
                .set(ExamSession::getStatus, ExamSessionStatus.AUTO_SUBMITTED)
                .set(ExamSession::getSubmitTime, now)
                .set(ExamSession::getTimeSpent, elapsedSeconds(session, now));
        examSessionMapper.update(null, updateWrapper);
    }

    /**
     * 作答耗时（秒）。正常会话必有 startTime；历史/导入数据可能缺失（start_time IS NULL），
     * 此时回退 createdAt，二者皆空按 0 处理；并对时钟回拨产生的负值钳到 0。
     */
    private int elapsedSeconds(ExamSession session, LocalDateTime now) {
        LocalDateTime start = session.getStartTime() != null ? session.getStartTime() : session.getCreatedAt();
        if (start == null) {
            return 0;
        }
        long seconds = ChronoUnit.SECONDS.between(start, now);
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, seconds));
    }

    /**
     * 生成并固化本次考试的乱序方案（W-07）。
     *
     * <p>题目乱序与选项乱序各自独立由试卷开关控制；只有试卷确实关联了题目时才落方案。
     * 选项乱序只统计选择题的原题选项个数，判断题/主观题不进映射（避免语义反转）。</p>
     */
    private void applyShufflePlan(ExamSession session, ExamPaper paper) {
        if (shuffleComponent == null || examQuestionService == null) {
            return;
        }
        List<ExamQuestion> examQuestions = examQuestionService.list(
                new LambdaQueryWrapper<ExamQuestion>()
                        .eq(ExamQuestion::getExamPaperId, paper.getId())
                        .orderByAsc(ExamQuestion::getOrderIndex));
        if (examQuestions == null || examQuestions.isEmpty()) {
            return;
        }

        List<Long> questionIds = examQuestions.stream()
                .map(ExamQuestion::getQuestionId)
                .filter(Objects::nonNull)
                .toList();
        if (questionIds.isEmpty()) {
            return;
        }

        boolean shuffleQuestions = Boolean.TRUE.equals(paper.getShuffleQuestions());
        boolean shuffleOptions = Boolean.TRUE.equals(paper.getShuffleOptions());
        if (!shuffleQuestions && !shuffleOptions) {
            return;
        }

        if (shuffleQuestions) {
            session.setQuestionOrder(shuffleComponent.generateQuestionOrder(questionIds));
        }

        if (shuffleOptions) {
            Map<Long, Integer> optionCounts = new HashMap<>();
            if (questionService != null) {
                List<Question> questions = questionService.listByIds(questionIds);
                if (questions != null) {
                    for (Question q : questions) {
                        if (q == null || q.getId() == null || !shuffleComponent.isChoiceType(q.getType())) {
                            continue;
                        }
                        List<String> options = parseOptions(q.getOptions());
                        if (options.size() >= 2) {
                            optionCounts.put(q.getId(), options.size());
                        }
                    }
                }
            }
            session.setOptionOrders(shuffleComponent.generateOptionOrders(optionCounts));
        }
    }

    /** 解析题目选项 JSON：数组直接用，字符串按换行切分，异常回退空列表。 */
    private List<String> parseOptions(String raw) {
        if (raw == null || raw.isBlank()) {
            return Collections.emptyList();
        }
        String value = raw.trim();
        try {
            if (value.startsWith("[")) {
                List<String> parsed = objectMapper.readValue(value, new TypeReference<List<String>>() {});
                return parsed == null ? Collections.emptyList() : parsed;
            }
        } catch (JsonProcessingException e) {
            log.warn("题目选项非标准 JSON，按换行切分兜底: {}", e.getMessage());
            // 落到下方的纯文本切分
        }
        List<String> lines = new ArrayList<>();
        for (String line : value.split("\\r?\\n")) {
            if (!line.isBlank()) {
                lines.add(line.trim());
            }
        }
        return lines;
    }

    /**
     * 将Map转换为JSON字符串。
     * 修复 P1-13：原手拼 StringBuilder 不转义引号/反斜杠/换行，答案含特殊字符即生成非法 JSON。
     * 现委托 Jackson 序列化，任何值均可正确转义。
     */
    public String mapToJson(Map<String, Object> map) {
        if (map == null || map.isEmpty()) {
            return "{}";
        }
        try {
            return objectMapper.writeValueAsString(map);
        } catch (JsonProcessingException e) {
            log.error("查询考试会话失败: {}", e.getMessage(), e);
            throw new BusinessException("答案序列化失败");
        }
    }
}
