package com.aicourse.assessment.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.assessment.model.command.PeerReviewConfigDTO;
import com.aicourse.assessment.model.command.PeerReviewSubmitDTO;
import com.aicourse.assessment.model.PeerReviewAssignment;
import com.aicourse.assessment.model.PeerReviewConfig;
import com.aicourse.assessment.model.PeerReviewFlag;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;
import com.aicourse.course.model.TaskRubricCriterion;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.assessment.infrastructure.PeerReviewAssignmentMapper;
import com.aicourse.assessment.infrastructure.PeerReviewConfigMapper;
import com.aicourse.assessment.infrastructure.PeerReviewFlagMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.assessment.domain.PeerReviewService;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.TaskRubricService;
import com.aicourse.course.domain.TaskService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.assessment.model.PeerReviewVOs;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

/** 作业自评/互评（L0-05）：分配、匿名评价、质量提示与形成性汇总。 */
@Slf4j
@Service
public class PeerReviewServiceImpl implements PeerReviewService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final BigDecimal DEFAULT_MAX_SCORE = new BigDecimal("100");
    private static final Set<String> SUBMITTED_STATUSES = Set.of("SUBMITTED", "RESUBMITTED", "GRADED");

    private final PeerReviewConfigMapper configMapper;
    private final PeerReviewAssignmentMapper assignmentMapper;
    private final PeerReviewFlagMapper flagMapper;
    private final TaskService taskService;
    private final SubmissionService submissionService;
    private final UserService userService;
    private final TaskRubricService rubricService;
    private final CourseAccessControl accessControl;

    public PeerReviewServiceImpl(PeerReviewConfigMapper configMapper,
                                 PeerReviewAssignmentMapper assignmentMapper,
                                 PeerReviewFlagMapper flagMapper,
                                 TaskService taskService,
                                 SubmissionService submissionService,
                                 UserService userService,
                                 TaskRubricService rubricService,
                                 CourseAccessControl accessControl) {
        this.configMapper = configMapper;
        this.assignmentMapper = assignmentMapper;
        this.flagMapper = flagMapper;
        this.taskService = taskService;
        this.submissionService = submissionService;
        this.userService = userService;
        this.rubricService = rubricService;
        this.accessControl = accessControl;
    }

    @Override
    public PeerReviewVOs.ConfigVO getConfig(Long taskId, Authentication auth) {
        Task task = requireTask(taskId);
        accessControl.assertCanReadTask(task, auth);
        return toConfigVO(taskId, findConfig(taskId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PeerReviewVOs.ConfigVO saveConfig(Long taskId, PeerReviewConfigDTO dto, Authentication auth) {
        Task task = requireTask(taskId);
        accessControl.assertCanManageCourseForWrite(task.getCourseId(), auth);
        if (dto == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "配置不能为空");
        }
        BigDecimal self = scale(dto.getSelfWeight());
        BigDecimal peer = scale(dto.getPeerWeight());
        if (self.signum() < 0 || peer.signum() < 0 || self.compareTo(HUNDRED) > 0
                || peer.compareTo(HUNDRED) > 0 || self.add(peer).compareTo(HUNDRED) > 0) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "自评/互评权重须在 0–100% 之间且合计不超过 100%");
        }
        int reviewerCount = dto.getReviewerCount() == null ? 2 : dto.getReviewerCount();
        if (reviewerCount < 1 || reviewerCount > 5) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "每份提交的互评人数须在 1–5 之间");
        }
        boolean enabled = Boolean.TRUE.equals(dto.getEnabled());
        if (enabled && self.add(peer).signum() == 0) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "启用自评/互评时，自评与互评权重不能都为 0");
        }
        PeerReviewConfig config = findConfig(taskId);
        if (config == null) {
            config = new PeerReviewConfig();
            config.setTaskId(taskId);
        }
        config.setEnabled(enabled);
        config.setSelfWeight(self);
        config.setPeerWeight(peer);
        config.setReviewerCount(reviewerCount);
        config.setAnonymous(true);
        if (config.getId() == null) {
            configMapper.insert(config);
        } else {
            configMapper.updateById(config);
        }
        return toConfigVO(taskId, config);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int generate(Long taskId, Authentication auth) {
        Task task = requireTask(taskId);
        accessControl.assertCanManageCourseForWrite(task.getCourseId(), auth);
        PeerReviewConfig config = findConfig(taskId);
        if (config == null || !Boolean.TRUE.equals(config.getEnabled())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "请先启用自评/互评并保存权重");
        }
        BigDecimal selfWeight = scale(config.getSelfWeight());
        BigDecimal peerWeight = scale(config.getPeerWeight());
        if (selfWeight.add(peerWeight).signum() == 0) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "自评与互评权重不能都为 0");
        }
        if (task.getDueDate() != null && LocalDateTime.now().isBefore(task.getDueDate())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "作业截止后才能分配互评");
        }
        List<Submission> submissions = latestSubmissions(taskId);
        if (submissions.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "暂无已提交作业，无法分配");
        }
        if (peerWeight.signum() > 0 && submissions.size() < 2) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "互评至少需要 2 份已提交作业");
        }
        List<PeerReviewAssignment> existing = assignmentMapper.selectList(
                new LambdaQueryWrapper<PeerReviewAssignment>().eq(PeerReviewAssignment::getTaskId, taskId));
        if (existing.stream().anyMatch(row -> PeerReviewAssignment.SUBMITTED.equals(row.getStatus()))) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "已有学生提交评价，不能重新分配；请先作废相关评价");
        }
        if (!existing.isEmpty()) {
            List<Long> ids = existing.stream().map(PeerReviewAssignment::getId).collect(Collectors.toList());
            flagMapper.delete(new LambdaQueryWrapper<PeerReviewFlag>().in(PeerReviewFlag::getAssignmentId, ids));
            assignmentMapper.delete(new LambdaQueryWrapper<PeerReviewAssignment>()
                    .eq(PeerReviewAssignment::getTaskId, taskId));
        }
        int reviewerCount = config.getReviewerCount() == null ? 2 : config.getReviewerCount();
        int created = 0;
        for (Submission submission : submissions) {
            if (selfWeight.signum() > 0) {
                insertAssignment(taskId, submission, submission.getStudentId(), true);
                created++;
            }
            if (peerWeight.signum() > 0) {
                List<Long> candidates = submissions.stream()
                        .filter(other -> !other.getStudentId().equals(submission.getStudentId()))
                        .map(Submission::getStudentId)
                        .distinct()
                        .collect(Collectors.toCollection(ArrayList::new));
                Collections.shuffle(candidates, new Random(taskId * 1_000_003L + submission.getId()));
                for (Long reviewerId : candidates.subList(0, Math.min(reviewerCount, candidates.size()))) {
                    insertAssignment(taskId, submission, reviewerId, false);
                    created++;
                }
            }
        }
        return created;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int clear(Long taskId, Authentication auth) {
        Task task = requireTask(taskId);
        accessControl.assertCanManageCourseForWrite(task.getCourseId(), auth);
        List<PeerReviewAssignment> assignments = assignmentMapper.selectList(
                new LambdaQueryWrapper<PeerReviewAssignment>().eq(PeerReviewAssignment::getTaskId, taskId));
        if (assignments.stream().anyMatch(row -> PeerReviewAssignment.SUBMITTED.equals(row.getStatus()))) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "已有学生提交评价，不能清空；请先作废相关评价");
        }
        if (!assignments.isEmpty()) {
            List<Long> ids = assignments.stream().map(PeerReviewAssignment::getId).collect(Collectors.toList());
            flagMapper.delete(new LambdaQueryWrapper<PeerReviewFlag>().in(PeerReviewFlag::getAssignmentId, ids));
            assignmentMapper.delete(new LambdaQueryWrapper<PeerReviewAssignment>()
                    .eq(PeerReviewAssignment::getTaskId, taskId));
        }
        configMapper.delete(new LambdaQueryWrapper<PeerReviewConfig>()
                .eq(PeerReviewConfig::getTaskId, taskId));
        return assignments.size();
    }

    @Override
    public List<PeerReviewVOs.AssignmentVO> listAssignments(Long taskId, String status, Authentication auth) {
        Task task = requireTask(taskId);
        accessControl.assertCanManageCourseForWrite(task.getCourseId(), auth);
        LambdaQueryWrapper<PeerReviewAssignment> query = new LambdaQueryWrapper<PeerReviewAssignment>()
                .eq(PeerReviewAssignment::getTaskId, taskId)
                .orderByAsc(PeerReviewAssignment::getSubmissionId)
                .orderByAsc(PeerReviewAssignment::getId);
        if (status != null && !status.isBlank()) {
            query.eq(PeerReviewAssignment::getStatus, status.trim().toUpperCase());
        }
        return toAssignmentVOs(task, assignmentMapper.selectList(query), true);
    }

    @Override
    public List<PeerReviewVOs.AssignmentVO> listMine(Long taskId, Authentication auth) {
        Task task = requireTask(taskId);
        accessControl.assertCanReadTask(task, auth);
        PeerReviewConfig config = findConfig(taskId);
        if (config == null || !Boolean.TRUE.equals(config.getEnabled())) {
            return List.of();
        }
        Long userId = currentUserId(auth);
        List<PeerReviewAssignment> mine = assignmentMapper.selectList(
                new LambdaQueryWrapper<PeerReviewAssignment>()
                        .eq(PeerReviewAssignment::getTaskId, taskId)
                        .eq(PeerReviewAssignment::getReviewerId, userId)
                        .orderByAsc(PeerReviewAssignment::getSubmissionId));
        return toAssignmentVOs(task, mine, false);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PeerReviewVOs.AssignmentVO submit(Long taskId, Long assignmentId, PeerReviewSubmitDTO dto,
                                             Authentication auth) {
        Task task = requireTask(taskId);
        accessControl.assertCanReadTask(task, auth);
        PeerReviewConfig config = findConfig(taskId);
        if (config == null || !Boolean.TRUE.equals(config.getEnabled())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "该作业未启用自评/互评");
        }
        PeerReviewAssignment assignment = requireAssignment(taskId, assignmentId);
        if (!assignment.getReviewerId().equals(currentUserId(auth))) {
            throw new BusinessException(ApiCode.FORBIDDEN, "只能提交分配给自己的评价");
        }
        if (!PeerReviewAssignment.PENDING.equals(assignment.getStatus())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "该评价已提交或已作废");
        }
        if (dto == null || dto.getScore() == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "请填写评分");
        }
        BigDecimal max = task.getMaxScore() == null ? DEFAULT_MAX_SCORE : task.getMaxScore();
        BigDecimal score = dto.getScore().setScale(2, RoundingMode.HALF_UP);
        if (score.signum() < 0 || score.compareTo(max) > 0) {
            throw new BusinessException(ApiCode.BAD_REQUEST,
                    "评分须在 0–" + max.stripTrailingZeros().toPlainString() + " 之间");
        }
        String comment = dto.getComment() == null ? "" : dto.getComment().trim();
        if (comment.length() > 1000) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "评语不能超过 1000 字");
        }
        assignment.setScore(score);
        assignment.setComment(comment);
        assignment.setTimeSpentSeconds(dto.getTimeSpentSeconds());
        assignment.setSubmittedAt(LocalDateTime.now());
        assignment.setStatus(PeerReviewAssignment.SUBMITTED);
        assignmentMapper.updateById(assignment);
        refreshFlags(task, assignment, max);
        return toAssignmentVOs(task, List.of(assignment), false).get(0);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void voidAssignment(Long taskId, Long assignmentId, String reason, Authentication auth) {
        Task task = requireTask(taskId);
        accessControl.assertCanManageCourseForWrite(task.getCourseId(), auth);
        PeerReviewAssignment assignment = requireAssignment(taskId, assignmentId);
        if (PeerReviewAssignment.VOIDED.equals(assignment.getStatus())) {
            return;
        }
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "作废评价必须填写原因");
        }
        assignment.setStatus(PeerReviewAssignment.VOIDED);
        assignment.setVoidReason(reason.trim());
        assignmentMapper.updateById(assignment);
    }

    @Override
    public PeerReviewVOs.SummaryVO summary(Long taskId, Authentication auth) {
        Task task = requireTask(taskId);
        accessControl.assertCanManageCourseForWrite(task.getCourseId(), auth);
        PeerReviewConfig config = findConfig(taskId);
        PeerReviewVOs.SummaryVO vo = new PeerReviewVOs.SummaryVO();
        vo.setTaskId(taskId);
        vo.setEnabled(config != null && Boolean.TRUE.equals(config.getEnabled()));
        vo.setSelfWeight(config == null ? BigDecimal.ZERO : scale(config.getSelfWeight()));
        vo.setPeerWeight(config == null ? BigDecimal.ZERO : scale(config.getPeerWeight()));
        vo.setTeacherWeight(HUNDRED.subtract(vo.getSelfWeight()).subtract(vo.getPeerWeight()));
        List<PeerReviewAssignment> assignments = assignmentMapper.selectList(
                new LambdaQueryWrapper<PeerReviewAssignment>().eq(PeerReviewAssignment::getTaskId, taskId));
        List<PeerReviewAssignment> submitted = assignments.stream()
                .filter(row -> PeerReviewAssignment.SUBMITTED.equals(row.getStatus()))
                .collect(Collectors.toList());
        int voided = (int) assignments.stream()
                .filter(row -> PeerReviewAssignment.VOIDED.equals(row.getStatus())).count();
        vo.setTotalAssignments(assignments.size());
        vo.setSubmittedAssignments(submitted.size());
        vo.setPendingAssignments(assignments.size() - submitted.size() - voided);
        vo.setVoidedAssignments(voided);
        Set<Long> assignmentIds = assignments.stream().map(PeerReviewAssignment::getId).collect(Collectors.toSet());
        List<PeerReviewFlag> flags = assignmentIds.isEmpty() ? List.of() : flagMapper.selectList(
                new LambdaQueryWrapper<PeerReviewFlag>().in(PeerReviewFlag::getAssignmentId, assignmentIds));
        vo.setFlaggedAssignments((int) flags.stream().map(PeerReviewFlag::getAssignmentId).distinct().count());
        vo.setParticipationRate(rate(submitted.size(), assignments.size()));

        Map<Long, Submission> submissionMap = submissionService.listByIds(
                        assignments.stream().map(PeerReviewAssignment::getSubmissionId).distinct().toList())
                .stream().collect(Collectors.toMap(Submission::getId, row -> row, (a, b) -> a));
        Map<Long, String> names = userNames(assignments.stream()
                .map(PeerReviewAssignment::getSubmitterId).collect(Collectors.toSet()));
        Map<Long, List<PeerReviewAssignment>> bySubmission = assignments.stream()
                .collect(Collectors.groupingBy(PeerReviewAssignment::getSubmissionId, LinkedHashMap::new,
                        Collectors.toList()));
        List<PeerReviewVOs.SummaryItemVO> items = new ArrayList<>();
        for (Map.Entry<Long, List<PeerReviewAssignment>> entry : bySubmission.entrySet()) {
            Submission submission = submissionMap.get(entry.getKey());
            if (submission == null) {
                continue;
            }
            List<PeerReviewAssignment> rows = entry.getValue();
            BigDecimal selfScore = componentScore(rows, true);
            BigDecimal peerScore = componentScore(rows, false);
            PeerReviewVOs.SummaryItemVO item = new PeerReviewVOs.SummaryItemVO();
            item.setSubmissionId(submission.getId());
            item.setStudentName(names.getOrDefault(submission.getStudentId(), "学生 #" + submission.getStudentId()));
            item.setTeacherScore(submission.getScore());
            item.setSelfScore(selfScore);
            item.setPeerScore(peerScore);
            item.setSelfParticipation(participation(rows, true));
            item.setPeerParticipation(participation(rows, false));
            item.setFlagCount((int) rows.stream()
                    .filter(row -> flags.stream().anyMatch(flag -> flag.getAssignmentId().equals(row.getId())))
                    .count());
            if (submission.getScore() != null) {
                item.setWeightedScore(weighted(submission.getScore(), selfScore, peerScore,
                        vo.getSelfWeight(), vo.getPeerWeight()));
            }
            items.add(item);
        }
        items.sort(Comparator.comparing(PeerReviewVOs.SummaryItemVO::getSubmissionId));
        vo.setItems(items);
        return vo;
    }

    @Override
    public List<PeerReviewVOs.FlagVO> flags(Long taskId, Authentication auth) {
        Task task = requireTask(taskId);
        accessControl.assertCanManageCourseForWrite(task.getCourseId(), auth);
        List<Long> ids = assignmentMapper.selectList(new LambdaQueryWrapper<PeerReviewAssignment>()
                        .eq(PeerReviewAssignment::getTaskId, taskId))
                .stream().map(PeerReviewAssignment::getId).collect(Collectors.toList());
        if (ids.isEmpty()) {
            return List.of();
        }
        return flagMapper.selectList(new LambdaQueryWrapper<PeerReviewFlag>()
                        .in(PeerReviewFlag::getAssignmentId, ids)
                        .orderByAsc(PeerReviewFlag::getAssignmentId))
                .stream().map(row -> {
                    PeerReviewVOs.FlagVO vo = new PeerReviewVOs.FlagVO();
                    vo.setFlagType(row.getFlagType());
                    vo.setDetail(row.getDetail());
                    return vo;
                }).collect(Collectors.toList());
    }

    private void refreshFlags(Task task, PeerReviewAssignment assignment, BigDecimal max) {
        flagMapper.delete(new LambdaQueryWrapper<PeerReviewFlag>()
                .eq(PeerReviewFlag::getAssignmentId, assignment.getId()));
        List<PeerReviewFlag> flags = new ArrayList<>();
        String comment = assignment.getComment() == null ? "" : assignment.getComment().trim();
        if (comment.length() < 10) {
            flags.add(flag(assignment.getId(), PeerReviewFlag.TOO_SHORT, "评语少于 10 字"));
        }
        if (assignment.getTimeSpentSeconds() != null && assignment.getTimeSpentSeconds() < 60) {
            flags.add(flag(assignment.getId(), PeerReviewFlag.TOO_FAST, "评价耗时少于 60 秒"));
        }
        if (!Boolean.TRUE.equals(assignment.getIsSelf())) {
            List<PeerReviewAssignment> others = assignmentMapper.selectList(
                    new LambdaQueryWrapper<PeerReviewAssignment>()
                            .eq(PeerReviewAssignment::getTaskId, task.getId())
                            .eq(PeerReviewAssignment::getSubmissionId, assignment.getSubmissionId())
                            .eq(PeerReviewAssignment::getStatus, PeerReviewAssignment.SUBMITTED)
                            .eq(PeerReviewAssignment::getIsSelf, false)
                            .ne(PeerReviewAssignment::getId, assignment.getId()));
            if (!others.isEmpty()) {
                BigDecimal avg = others.stream().map(PeerReviewAssignment::getScore)
                        .filter(score -> score != null)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                        .divide(new BigDecimal(others.size()), 2, RoundingMode.HALF_UP);
                BigDecimal diff = assignment.getScore().subtract(avg).abs();
                if (diff.multiply(HUNDRED).divide(max, 2, RoundingMode.HALF_UP).compareTo(new BigDecimal("20")) > 0) {
                    flags.add(flag(assignment.getId(), PeerReviewFlag.DEVIATION,
                            "与同份提交其他互评分偏离超过 20%（均分 " + avg.stripTrailingZeros().toPlainString() + "）"));
                }
            }
        }
        for (PeerReviewFlag flag : flags) {
            try {
                flagMapper.insert(flag);
            } catch (Exception ex) {
                log.warn("互评质量标记写入失败（不影响评价提交）: {}", ex.getMessage());
            }
        }
    }

    private PeerReviewFlag flag(Long assignmentId, String type, String detail) {
        PeerReviewFlag flag = new PeerReviewFlag();
        flag.setAssignmentId(assignmentId);
        flag.setFlagType(type);
        flag.setDetail(detail);
        return flag;
    }

    private BigDecimal weighted(BigDecimal teacher, BigDecimal self, BigDecimal peer,
                                BigDecimal selfWeight, BigDecimal peerWeight) {
        BigDecimal teacherWeight = HUNDRED.subtract(selfWeight).subtract(peerWeight);
        return teacher.multiply(teacherWeight)
                .add(self.multiply(selfWeight))
                .add(peer.multiply(peerWeight))
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }

    private BigDecimal componentScore(List<PeerReviewAssignment> rows, boolean self) {
        List<BigDecimal> scores = rows.stream()
                .filter(row -> Boolean.TRUE.equals(row.getIsSelf()) == self)
                .filter(row -> PeerReviewAssignment.SUBMITTED.equals(row.getStatus()))
                .map(PeerReviewAssignment::getScore)
                .filter(score -> score != null)
                .sorted()
                .collect(Collectors.toList());
        if (scores.isEmpty()) {
            return BigDecimal.ZERO;
        }
        BigDecimal median = median(scores);
        return median.multiply(participation(rows, self)).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }

    private BigDecimal participation(List<PeerReviewAssignment> rows, boolean self) {
        long total = rows.stream().filter(row -> Boolean.TRUE.equals(row.getIsSelf()) == self)
                .filter(row -> !PeerReviewAssignment.VOIDED.equals(row.getStatus())).count();
        long done = rows.stream().filter(row -> Boolean.TRUE.equals(row.getIsSelf()) == self)
                .filter(row -> PeerReviewAssignment.SUBMITTED.equals(row.getStatus())).count();
        return rate(done, total);
    }

    private BigDecimal median(List<BigDecimal> sorted) {
        int size = sorted.size();
        if (size % 2 == 1) {
            return sorted.get(size / 2);
        }
        return sorted.get(size / 2 - 1).add(sorted.get(size / 2))
                .divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal rate(long part, long total) {
        if (total <= 0) {
            return BigDecimal.ZERO;
        }
        return new BigDecimal(part).multiply(HUNDRED)
                .divide(new BigDecimal(total), 2, RoundingMode.HALF_UP);
    }

    private List<PeerReviewVOs.AssignmentVO> toAssignmentVOs(Task task, List<PeerReviewAssignment> rows,
                                                             boolean withNames) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, Submission> submissions = submissionService.listByIds(
                        rows.stream().map(PeerReviewAssignment::getSubmissionId).distinct().toList())
                .stream().collect(Collectors.toMap(Submission::getId, row -> row, (a, b) -> a));
        Map<Long, List<PeerReviewVOs.FlagVO>> flags = flagsByAssignment(
                rows.stream().map(PeerReviewAssignment::getId).collect(Collectors.toList()));
        Map<Long, String> names = withNames ? userNames(rows.stream()
                .flatMap(row -> java.util.stream.Stream.of(row.getReviewerId(), row.getSubmitterId()))
                .collect(Collectors.toSet())) : Map.of();
        List<PeerReviewVOs.CriterionVO> rubric = rubricService.listByTask(task.getId()).stream()
                .map(this::toCriterion).collect(Collectors.toList());
        List<PeerReviewVOs.AssignmentVO> result = new ArrayList<>();
        for (PeerReviewAssignment row : rows) {
            Submission submission = submissions.get(row.getSubmissionId());
            PeerReviewVOs.AssignmentVO vo = new PeerReviewVOs.AssignmentVO();
            vo.setId(row.getId());
            vo.setTaskId(row.getTaskId());
            vo.setSubmissionId(row.getSubmissionId());
            vo.setIsSelf(Boolean.TRUE.equals(row.getIsSelf()));
            vo.setStatus(row.getStatus());
            vo.setScore(row.getScore());
            vo.setComment(row.getComment());
            vo.setTimeSpentSeconds(row.getTimeSpentSeconds());
            vo.setSubmittedAt(row.getSubmittedAt());
            vo.setContent(submission == null ? null : submission.getContent());
            vo.setFileUrls(submission == null ? List.of() : parseUrls(submission.getFileUrls()));
            vo.setMaxScore(task.getMaxScore() == null ? DEFAULT_MAX_SCORE : task.getMaxScore());
            vo.setRubric(rubric);
            vo.setFlags(flags.getOrDefault(row.getId(), List.of()));
            vo.setCanSubmit(PeerReviewAssignment.PENDING.equals(row.getStatus()));
            if (withNames) {
                vo.setReviewerName(names.getOrDefault(row.getReviewerId(), "用户 #" + row.getReviewerId()));
                vo.setSubmitterName(names.getOrDefault(row.getSubmitterId(), "用户 #" + row.getSubmitterId()));
            }
            result.add(vo);
        }
        return result;
    }

    private Map<Long, List<PeerReviewVOs.FlagVO>> flagsByAssignment(List<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return flagMapper.selectList(new LambdaQueryWrapper<PeerReviewFlag>()
                        .in(PeerReviewFlag::getAssignmentId, ids))
                .stream().collect(Collectors.groupingBy(PeerReviewFlag::getAssignmentId,
                        Collectors.mapping(row -> {
                            PeerReviewVOs.FlagVO vo = new PeerReviewVOs.FlagVO();
                            vo.setFlagType(row.getFlagType());
                            vo.setDetail(row.getDetail());
                            return vo;
                        }, Collectors.toList())));
    }

    private PeerReviewVOs.CriterionVO toCriterion(TaskRubricCriterion row) {
        PeerReviewVOs.CriterionVO vo = new PeerReviewVOs.CriterionVO();
        vo.setName(row.getName());
        vo.setMaxScore(row.getMaxScore());
        vo.setDescription(row.getDescription());
        return vo;
    }

    private List<String> parseUrls(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            List<String> urls = JSON.readValue(raw, new TypeReference<List<String>>() { });
            return urls.stream().filter(url -> url != null && !url.isBlank()).collect(Collectors.toList());
        } catch (Exception ex) {
            log.warn("附件 URL 非 JSON 数组，回退逗号分隔解析: {}", ex.getMessage());
            return java.util.Arrays.stream(raw.split(","))
                    .map(String::trim).filter(url -> !url.isEmpty()).collect(Collectors.toList());
        }
    }

    private Map<Long, String> userNames(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> names = new HashMap<>();
        for (User user : userService.listByIds(ids)) {
            String name = user.getFullName() == null || user.getFullName().isBlank()
                    ? user.getUsername() : user.getFullName();
            names.put(user.getId(), name);
        }
        return names;
    }

    private List<Submission> latestSubmissions(Long taskId) {
        List<Submission> rows = submissionService.list(new LambdaQueryWrapper<Submission>()
                .eq(Submission::getTaskId, taskId)
                .in(Submission::getStatus, SUBMITTED_STATUSES)
                .orderByAsc(Submission::getId));
        Map<Long, Submission> latest = new LinkedHashMap<>();
        for (Submission row : rows) {
            latest.put(row.getStudentId(), row);
        }
        return new ArrayList<>(latest.values());
    }

    private void insertAssignment(Long taskId, Submission submission, Long reviewerId, boolean self) {
        PeerReviewAssignment row = new PeerReviewAssignment();
        row.setTaskId(taskId);
        row.setSubmissionId(submission.getId());
        row.setReviewerId(reviewerId);
        row.setSubmitterId(submission.getStudentId());
        row.setIsSelf(self);
        row.setStatus(PeerReviewAssignment.PENDING);
        assignmentMapper.insert(row);
    }

    private PeerReviewVOs.ConfigVO toConfigVO(Long taskId, PeerReviewConfig config) {
        PeerReviewVOs.ConfigVO vo = new PeerReviewVOs.ConfigVO();
        vo.setTaskId(taskId);
        vo.setEnabled(config != null && Boolean.TRUE.equals(config.getEnabled()));
        vo.setSelfWeight(config == null ? BigDecimal.ZERO : scale(config.getSelfWeight()));
        vo.setPeerWeight(config == null ? new BigDecimal("10") : scale(config.getPeerWeight()));
        vo.setTeacherWeight(HUNDRED.subtract(vo.getSelfWeight()).subtract(vo.getPeerWeight()));
        if (config == null || config.getReviewerCount() == null) {
            vo.setReviewerCount(2);
        } else {
            vo.setReviewerCount(config.getReviewerCount());
        }
        vo.setAnonymous(true);
        return vo;
    }

    private PeerReviewConfig findConfig(Long taskId) {
        return configMapper.selectOne(new LambdaQueryWrapper<PeerReviewConfig>()
                .eq(PeerReviewConfig::getTaskId, taskId).last("limit 1"));
    }

    private PeerReviewAssignment requireAssignment(Long taskId, Long assignmentId) {
        PeerReviewAssignment assignment = assignmentId == null ? null : assignmentMapper.selectById(assignmentId);
        if (assignment == null || !taskId.equals(assignment.getTaskId())) {
            throw new BusinessException(ApiCode.NOT_FOUND, "评价任务不存在");
        }
        return assignment;
    }

    private Task requireTask(Long taskId) {
        Task task = taskId == null ? null : taskService.getById(taskId);
        if (task == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "任务不存在");
        }
        return task;
    }

    private Long currentUserId(Authentication auth) {
        Object principal = auth == null ? null : auth.getPrincipal();
        if (principal instanceof Long id) {
            return id;
        }
        throw new BusinessException(ApiCode.UNAUTHORIZED, "未登录");
    }

    private BigDecimal scale(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(2, RoundingMode.HALF_UP);
    }
}
