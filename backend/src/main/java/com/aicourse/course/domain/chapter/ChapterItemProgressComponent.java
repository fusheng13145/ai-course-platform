package com.aicourse.course.domain.chapter;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.domain.chapter.ChapterItemRules;
import com.aicourse.course.model.command.ChapterItemProgressDTO;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.ChapterItemProgress;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.learning.model.LearningRecord;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.course.infrastructure.ChapterItemProgressMapper;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.learning.domain.LearningRecordService;
import com.aicourse.learning.domain.VideoLearningRecordService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 学生任务点进度协作者：学习进度上报、完成判定、课程进度回写。
 *
 * <p><b>完成判定只认服务端累计值</b>：视频沿用既有反拖拽的有效观看时长（{@link VideoLearningRecordService#updateProgress}），
 * 图文 / 文档的停留时长受「累计停留 ≤ 自计时锚点起的真实秒数 + 容差」约束——客户端把 600 秒塞进一次心跳、
 * 或连发心跳，都只能记下首报额度与容差（见 {@link #creditDwell}）。
 * 章节测验与作业以提交为准（见 {@link ChapterQuizComponent} 与 {@link #markAssignmentSubmitted}），
 * 进度上报不改变它们的完成态。V47 起本表是唯一的完成态真相源。</p>
 */
@Component
public class ChapterItemProgressComponent {

    private static final Logger log = LoggerFactory.getLogger(ChapterItemProgressComponent.class);

    /** 首次上报、或中断后回来时可入账的停留秒数上限（没有连续心跳可对照时的保守值）。 */
    static final int MAX_FIRST_DWELL_SECONDS = 15;
    /** 停留时长的真实时间容差：抵消定时器抖动与库端秒级取整。 */
    static final int DWELL_TOLERANCE_SECONDS = 5;
    /** 单次心跳可记的停留秒数硬上限。 */
    static final int MAX_DWELL_PER_REPORT = 600;
    /** 心跳间隔超过该秒数视为中断（正常心跳每 15 秒一次），中断后的上报只按首报额度入账。 */
    static final long MAX_HEARTBEAT_GAP_SECONDS = 60;
    /** 视频阈值设为 100% 时，须播放到结尾且有效观看不低于 90% 才算完成（末尾抖动不至于永远差几秒）。 */
    private static final int VIDEO_END_MIN_PERCENT = 90;

    private final ChapterItemManageComponent manage;
    private final ChapterItemMapper itemMapper;
    private final ChapterItemProgressMapper progressMapper;
    private final VideoLearningRecordService videoLearningRecordService;
    private final CourseChapterService chapterService;
    private final CourseEnrollmentService enrollmentService;
    private final com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent gradeAutoRecalc;
    private final LearningRecordService learningRecordService;

    public ChapterItemProgressComponent(ChapterItemManageComponent manage,
                                        ChapterItemMapper itemMapper,
                                        ChapterItemProgressMapper progressMapper,
                                        VideoLearningRecordService videoLearningRecordService,
                                        CourseChapterService chapterService,
                                        CourseEnrollmentService enrollmentService,
                                        com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent gradeAutoRecalc,
                                        LearningRecordService learningRecordService) {
        this.manage = manage;
        this.itemMapper = itemMapper;
        this.progressMapper = progressMapper;
        this.videoLearningRecordService = videoLearningRecordService;
        this.chapterService = chapterService;
        this.enrollmentService = enrollmentService;
        this.gradeAutoRecalc = gradeAutoRecalc;
        this.learningRecordService = learningRecordService;
    }

    /** 进度上报：视频心跳（播放位置 / 总时长 / 是否播完）或图文 / 文档停留时长。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> report(Long userId, Long courseId, Long itemId, ChapterItemProgressDTO dto) {
        ChapterItem item = requireStudentItem(userId, courseId, itemId);
        ChapterItemProgress progress = find(userId, itemId);
        boolean isNew = progress == null;
        if (isNew) {
            progress = newProgress(userId, item);
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime last = progress.getUpdatedAt() != null ? progress.getUpdatedAt() : progress.getCreatedAt();
        // 记录上报前的累计值：本次新增的有效学习秒数 = 上报后 − 上报前（只记服务端已认可的增量）
        int priorWatched = nz(progress.getWatchedSeconds());
        int priorDwell = nz(progress.getDwellSeconds());

        boolean completed = Boolean.TRUE.equals(progress.getCompleted());
        boolean justCompleted = false;
        switch (String.valueOf(item.getItemType())) {
            case ChapterItem.TYPE_VIDEO -> {
                if (dto.getPosition() != null && item.getResourceId() != null) {
                    var record = videoLearningRecordService.updateProgress(userId, item.getResourceId(),
                            nonNegative(dto.getPosition()), nonNegative(dto.getTotalDuration()),
                            dto.getPlaybackSpeed() != null ? dto.getPlaybackSpeed() : Double.valueOf(1.0));
                    int watched = nz(record.getWatchDuration());
                    int total = nz(record.getTotalDuration());
                    progress.setWatchedSeconds(Math.max(nz(progress.getWatchedSeconds()), watched));
                    progress.setLastPosition(record.getLastPosition() != null ? record.getLastPosition() : 0);
                    progress.setTotalDuration(total > 0 ? total : nz(progress.getTotalDuration()));
                    int required = ChapterItemRules.normalizeRequiredValue(ChapterItem.TYPE_VIDEO, item.getRequiredValue());
                    int watchedTotal = progress.getWatchedSeconds();
                    int knownTotal = progress.getTotalDuration();
                    boolean reached = knownTotal > 0 && watchedTotal * 100 >= knownTotal * required;
                    boolean endedComplete = required >= ChapterItemRules.MAX_VIDEO_PERCENT
                            && Boolean.TRUE.equals(dto.getEnded())
                            && knownTotal > 0 && watchedTotal * 100 >= knownTotal * VIDEO_END_MIN_PERCENT;
                    if (!completed && (reached || endedComplete)) {
                        completed = true;
                        justCompleted = true;
                    }
                }
            }
            case ChapterItem.TYPE_PAGE, ChapterItem.TYPE_DOCUMENT -> {
                if (dto.getDwellSeconds() != null && dto.getDwellSeconds() > 0) {
                    creditDwell(progress, dto.getDwellSeconds(), last, now, isNew);
                    int required = ChapterItemRules.normalizeRequiredValue(item.getItemType(), item.getRequiredValue());
                    if (!completed && Boolean.TRUE.equals(item.getIsTaskPoint()) && nz(progress.getDwellSeconds()) >= required) {
                        completed = true;
                        justCompleted = true;
                    }
                }
            }
            default -> {
                // 章节测验 / 作业以提交为准，进度上报不改变完成态
            }
        }
        if (completed) {
            progress.setCompleted(true);
            if (progress.getCompletedAt() == null) {
                progress.setCompletedAt(now);
            }
        }
        // 上报时间取服务端时钟并显式落库：停留时长的真实时间判定以它为「上次上报」依据
        progress.setUpdatedAt(now);
        upsert(progress, isNew);
        int studyDelta = Math.max(0, nz(progress.getWatchedSeconds()) - priorWatched)
                + Math.max(0, nz(progress.getDwellSeconds()) - priorDwell);
        recordStudyTime(userId, item, studyDelta);
        if (justCompleted) {
            refreshCourseProgress(userId, courseId);
            // 任务点完成率是成绩方案 TASK_POINT 维度的来源：完成即刻重算
            gradeAutoRecalc.recalcAfterCommit(userId, courseId);
        }
        return stateMap(progress, item);
    }

    /**
     * 把本次新增的<b>有效</b>学习秒数写入 {@code learning_records}。
     *
     * <p><b>为什么写这张表而不是 {@code course_enrollments.total_study_time}</b>：学生首页「学习时长」、
     * 学习趋势与热力图都只读 {@code learning_records}；再维护一份 {@code total_study_time} 就是第二套口径，
     * 两处迟早分叉。这里只往唯一消费源追加增量，读侧一行不改。</p>
     *
     * <p>增量来自服务端已认可的值（视频反拖拽后的有效观看、停留入账后的有效停留），
     * 客户端伪造心跳不会放大时长；写入失败只记 warn，学习进度本身不受影响。</p>
     */
    private void recordStudyTime(Long userId, ChapterItem item, int seconds) {
        if (seconds <= 0 || learningRecordService == null) {
            return;
        }
        try {
            // 同一学生、同一任务点、同一天只保留一行并累加：心跳每 15 秒一次，逐条插入会把表撑成流水账
            String marker = "\"itemId\":" + item.getId() + "}";
            LearningRecord existing = learningRecordService.getOne(new LambdaQueryWrapper<LearningRecord>()
                    .eq(LearningRecord::getUserId, userId)
                    .eq(LearningRecord::getCourseId, item.getCourseId())
                    .eq(LearningRecord::getActionType, "view")
                    .like(LearningRecord::getMetadata, marker)
                    .ge(LearningRecord::getCreatedAt, LocalDate.now().atStartOfDay())
                    .last("LIMIT 1"), false);
            if (existing != null) {
                existing.setDuration(nz(existing.getDuration()) + seconds);
                learningRecordService.updateById(existing);
                return;
            }
            LearningRecord record = new LearningRecord();
            record.setUserId(userId);
            record.setCourseId(item.getCourseId());
            record.setChapterId(item.getChapterId());
            record.setResourceId(item.getResourceId());
            record.setActionType("view");
            record.setDuration(seconds);
            record.setMetadata("{\"source\":\"task_point\",\"itemId\":" + item.getId() + "}");
            learningRecordService.save(record);
        } catch (RuntimeException e) {
            log.warn("任务点学习时长写入失败（不影响进度）: userId={}, itemId={}, err={}",
                    userId, item.getId(), e.getMessage());
        }
    }

    /**
     * 图文 / 文档停留入账。
     *
     * <p>不变量：{@code dwell_seconds ≤ (now − dwell_anchor) + 容差}——累计停留永远追不上自锚点起的真实时间，
     * 客户端把 600 秒塞进一次心跳、或连发心跳，都只能记下首报额度与容差。</p>
     *
     * <p>首次上报、以及中断（心跳间隔超过 {@link #MAX_HEARTBEAT_GAP_SECONDS}）后回来时没有连续心跳可对照，
     * 只信 {@link #MAX_FIRST_DWELL_SECONDS}，并把锚点重置为「当前累计恰好等于允许上限」的时刻：已累计的停留保留，
     * 此后仍须真实时间流过才能继续入账。</p>
     */
    private void creditDwell(ChapterItemProgress progress, int reported, LocalDateTime last, LocalDateTime now,
                             boolean isNew) {
        int dwell = nz(progress.getDwellSeconds());
        boolean interrupted = isNew || progress.getDwellAnchor() == null
                || secondsBetween(last, now) > MAX_HEARTBEAT_GAP_SECONDS;
        if (interrupted) {
            int valid = Math.min(reported, MAX_FIRST_DWELL_SECONDS);
            progress.setDwellAnchor(now.minusSeconds(Math.max(0, dwell + valid - DWELL_TOLERANCE_SECONDS)));
            progress.setDwellSeconds(dwell + valid);
            return;
        }
        long allowed = secondsBetween(progress.getDwellAnchor(), now) + DWELL_TOLERANCE_SECONDS - dwell;
        int valid = (int) Math.max(0, Math.min(Math.min(reported, secondsBetween(last, now) + DWELL_TOLERANCE_SECONDS),
                allowed));
        progress.setDwellSeconds(dwell + valid);
    }

    /** 两个时刻相差的秒数（四舍五入：库端 DATETIME 同样按秒取整）。 */
    private static long secondsBetween(LocalDateTime from, LocalDateTime to) {
        if (from == null || to == null) {
            return 0;
        }
        return Math.max(0, Math.round(Duration.between(from, to).toMillis() / 1000.0));
    }

    /** 章节测验提交后调用：首次提交即完成（成绩保存在作答记录里，这里只落完成态）。 */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> markQuizSubmitted(Long userId, ChapterItem item) {
        ChapterItemProgress progress = find(userId, item.getId());
        boolean isNew = progress == null;
        boolean justCompleted = false;
        if (isNew) {
            progress = newProgress(userId, item);
        }
        if (!Boolean.TRUE.equals(progress.getCompleted())) {
            progress.setCompleted(true);
            progress.setCompletedAt(LocalDateTime.now());
            justCompleted = true;
        }
        upsert(progress, isNew);
        if (justCompleted) {
            refreshCourseProgress(userId, item.getCourseId());
        }
        return stateMap(progress, item);
    }

    /**
     * 作业提交后调用：提交即完成（与章节测验同口径，完成态落 {@code chapter_item_progress}）。
     *
     * <p>V47 起 {@code chapter_item_progress} 是唯一的完成态真相源：作业型任务点原先靠
     * {@code task_completions} 与提交记录两处各判一次，现在提交记录统一回写到本表，
     * 对外完成度只读本表。</p>
     *
     * <p>该作业没有挂章节任务点时什么都不做（V46 的任务点由对账按作业的章节归属补建）。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void markAssignmentSubmitted(Long userId, Long taskId) {
        try {
            ChapterItem item = itemMapper.selectOne(new LambdaQueryWrapper<ChapterItem>()
                    .eq(ChapterItem::getTaskId, taskId)
                    .eq(ChapterItem::getItemType, ChapterItem.TYPE_ASSIGNMENT)
                    .last("LIMIT 1"));
            if (item == null) {
                return;
            }
            ChapterItemProgress progress = find(userId, item.getId());
            boolean isNew = progress == null;
            boolean justCompleted = false;
            if (isNew) {
                progress = newProgress(userId, item);
            }
            if (!Boolean.TRUE.equals(progress.getCompleted())) {
                progress.setCompleted(true);
                progress.setCompletedAt(LocalDateTime.now());
                justCompleted = true;
            }
            upsert(progress, isNew);
            if (justCompleted) {
                refreshCourseProgress(userId, item.getCourseId());
                // 作业提交同时影响 SUBMISSION 与 TASK_POINT 两个来源，一并重算
                gradeAutoRecalc.recalcAfterCommit(userId, item.getCourseId());
            }
        } catch (RuntimeException e) {
            // 完成态是派生读数：回写失败不影响提交本身
            log.warn("作业完成态回写失败: userId={}, taskId={}, err={}", userId, taskId, e.getMessage());
        }
    }

    /** 学生可操作的任务点：已审批选课、属于本课程、已发布、所在章节已发布。 */
    public ChapterItem requireStudentItem(Long userId, Long courseId, Long itemId) {
        assertApprovedStudent(userId, courseId);
        ChapterItem item = manage.requireItem(itemId);
        if (!Objects.equals(courseId, item.getCourseId())) {
            throw new BusinessException(ApiCode.NOT_FOUND, "任务点不存在");
        }
        if (!Boolean.TRUE.equals(item.getIsPublished())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "任务点未发布");
        }
        CourseChapter chapter = manage.requireChapter(item.getChapterId());
        if (!Boolean.TRUE.equals(chapter.getIsPublished())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "章节尚未发布，无权查看");
        }
        return item;
    }

    /** 学生写入学习数据的前置：必须持有<b>已审批通过</b>的选课记录（待审批 / 已退课不算）。 */
    public void assertApprovedStudent(Long userId, Long courseId) {
        if (userId == null || courseId == null || !enrollmentService.hasApprovedEnrollment(userId, courseId)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "尚未加入该课程，无权记录学习进度");
        }
    }

    public ChapterItemProgress find(Long userId, Long itemId) {
        return progressMapper.selectOne(new LambdaQueryWrapper<ChapterItemProgress>()
                .eq(ChapterItemProgress::getStudentId, userId)
                .eq(ChapterItemProgress::getItemId, itemId)
                .last("LIMIT 1"));
    }

    private ChapterItemProgress newProgress(Long userId, ChapterItem item) {
        ChapterItemProgress progress = new ChapterItemProgress();
        progress.setStudentId(userId);
        progress.setCourseId(item.getCourseId());
        progress.setChapterId(item.getChapterId());
        progress.setItemId(item.getId());
        progress.setWatchedSeconds(0);
        progress.setLastPosition(0);
        progress.setTotalDuration(0);
        progress.setDwellSeconds(0);
        progress.setCompleted(false);
        return progress;
    }

    /** 插入或更新；并发首报撞唯一键时转为更新。 */
    private void upsert(ChapterItemProgress progress, boolean isNew) {
        if (!isNew) {
            progressMapper.updateById(progress);
            return;
        }
        try {
            progressMapper.insert(progress);
        } catch (DuplicateKeyException e) {
            ChapterItemProgress existing = find(progress.getStudentId(), progress.getItemId());
            if (existing == null) {
                throw e;
            }
            progress.setId(existing.getId());
            progressMapper.updateById(progress);
        }
    }

    /**
     * 课程进度回写：已完成任务点 / 已发布章节里的任务点总数。
     * 没有任务点的课程不动进度（避免把既有读数清成 0）。
     */
    private void refreshCourseProgress(Long userId, Long courseId) {
        try {
            List<Long> publishedChapterIds = chapterService.list(new LambdaQueryWrapper<CourseChapter>()
                            .eq(CourseChapter::getCourseId, courseId)
                            .eq(CourseChapter::getIsPublished, true))
                    .stream().map(CourseChapter::getId).filter(Objects::nonNull).toList();
            if (publishedChapterIds.isEmpty()) {
                return;
            }
            long total = itemMapper.selectCount(new LambdaQueryWrapper<ChapterItem>()
                    .in(ChapterItem::getChapterId, publishedChapterIds)
                    .eq(ChapterItem::getIsTaskPoint, true)
                    .eq(ChapterItem::getIsPublished, true));
            if (total <= 0) {
                return;
            }
            long done = progressMapper.selectCount(new LambdaQueryWrapper<ChapterItemProgress>()
                    .eq(ChapterItemProgress::getStudentId, userId)
                    .eq(ChapterItemProgress::getCourseId, courseId)
                    .eq(ChapterItemProgress::getCompleted, true));
            int pct = (int) Math.min(100, Math.round(done * 100.0 / total));
            enrollmentService.update(new LambdaUpdateWrapper<CourseEnrollment>()
                    .eq(CourseEnrollment::getStudentId, userId)
                    .eq(CourseEnrollment::getCourseId, courseId)
                    .eq(CourseEnrollment::getIsActive, true)
                    .set(CourseEnrollment::getProgress, BigDecimal.valueOf(pct)));
        } catch (RuntimeException e) {
            // 进度回写是派生读数：失败不影响任务点完成本身
            log.warn("课程进度回写失败: userId={}, courseId={}, err={}", userId, courseId, e.getMessage());
        }
    }

    public Map<String, Object> stateMap(ChapterItemProgress progress, ChapterItem item) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("itemId", item.getId());
        state.put("completed", progress != null && Boolean.TRUE.equals(progress.getCompleted()));
        state.put("completedAt", progress != null && progress.getCompletedAt() != null ? progress.getCompletedAt().toString() : null);
        state.put("watchedSeconds", progress != null ? nz(progress.getWatchedSeconds()) : 0);
        state.put("lastPosition", progress != null ? nz(progress.getLastPosition()) : 0);
        state.put("totalDuration", progress != null ? nz(progress.getTotalDuration()) : 0);
        state.put("dwellSeconds", progress != null ? nz(progress.getDwellSeconds()) : 0);
        return state;
    }

    private static int nz(Integer value) {
        return value == null ? 0 : value;
    }

    /** 夹到非负；null 原样返回（保留原装箱值，不拆开再装回）。 */
    private static Integer nonNegative(Integer value) {
        return value != null && value < 0 ? Integer.valueOf(0) : value;
    }
}
