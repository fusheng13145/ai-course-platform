package com.aicourse.course.domain.chapter;

import com.aicourse.learning.domain.LearningRecordService;
import com.aicourse.learning.model.LearningRecord;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.command.ChapterItemProgressDTO;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.ChapterItemProgress;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.learning.model.VideoLearningRecord;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.ChapterItemMapper;
import com.aicourse.course.infrastructure.ChapterItemProgressMapper;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.learning.domain.VideoLearningRecordService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 学生任务点进度（V46）：停留时长受真实时间约束、视频阈值判定、课程进度回写、访问前置。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChapterItemProgressComponentTest {

    private static final Long STUDENT = 1L;
    private static final Long COURSE = 10L;
    private static final int TOLERANCE = ChapterItemProgressComponent.DWELL_TOLERANCE_SECONDS;

    @Mock private ChapterItemManageComponent manage;
    @Mock private ChapterItemMapper itemMapper;
    @Mock private ChapterItemProgressMapper progressMapper;
    @Mock private VideoLearningRecordService videoLearningRecordService;
    @Mock private CourseChapterService chapterService;
    @Mock private CourseEnrollmentService enrollmentService;
    @Mock private com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent gradeAutoRecalc;
    @Mock private com.aicourse.learning.domain.LearningRecordService learningRecordService;
    @InjectMocks private ChapterItemProgressComponent component;

    @BeforeEach
    void setUp() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, ChapterItem.class);
        TableInfoHelper.initTableInfo(assistant, ChapterItemProgress.class);
        TableInfoHelper.initTableInfo(assistant, CourseChapter.class);
        TableInfoHelper.initTableInfo(assistant, CourseEnrollment.class);

        when(enrollmentService.hasApprovedEnrollment(STUDENT, COURSE)).thenReturn(true);
        when(manage.requireChapter(1L)).thenReturn(publishedChapter());
        when(progressMapper.insert(any(ChapterItemProgress.class))).thenReturn(1);
    }

    // ===================== 作业提交即完成（V47） =====================

    /** 作业型任务点：作业 ID 挂在任务点上。 */
    private ChapterItem assignmentItem() {
        ChapterItem item = new ChapterItem();
        item.setId(7L);
        item.setChapterId(1L);
        item.setCourseId(COURSE);
        item.setItemType(ChapterItem.TYPE_ASSIGNMENT);
        item.setTaskId(21L);
        item.setIsTaskPoint(true);
        item.setIsPublished(true);
        return item;
    }

    @Test
    @DisplayName("作业提交-首次提交写入完成态（完成态落 chapter_item_progress）")
    void markAssignmentSubmitted_createsCompletedProgress() {
        when(itemMapper.selectOne(any())).thenReturn(assignmentItem());
        when(progressMapper.selectOne(any())).thenReturn(null);

        component.markAssignmentSubmitted(STUDENT, 21L);

        ArgumentCaptor<ChapterItemProgress> captor = ArgumentCaptor.forClass(ChapterItemProgress.class);
        verify(progressMapper).insert(captor.capture());
        ChapterItemProgress saved = captor.getValue();
        assertEquals(STUDENT, saved.getStudentId());
        assertEquals(7L, saved.getItemId());
        assertEquals(COURSE, saved.getCourseId());
        assertEquals(Boolean.TRUE, saved.getCompleted());
        assertNotNull(saved.getCompletedAt());
        // 作业提交完成即触发该生该课成绩自动重算（SUBMISSION / TASK_POINT 维度）
        verify(gradeAutoRecalc).recalcAfterCommit(STUDENT, COURSE);
    }

    @Test
    @DisplayName("作业提交-已有进度行时走更新分支，不重复插入")
    void markAssignmentSubmitted_updatesExisting() {
        when(itemMapper.selectOne(any())).thenReturn(assignmentItem());
        ChapterItemProgress existing = new ChapterItemProgress();
        existing.setId(31L);
        existing.setStudentId(STUDENT);
        existing.setItemId(7L);
        existing.setCourseId(COURSE);
        existing.setCompleted(false);
        when(progressMapper.selectOne(any())).thenReturn(existing);

        component.markAssignmentSubmitted(STUDENT, 21L);

        verify(progressMapper, never()).insert(any(ChapterItemProgress.class));
        verify(progressMapper).updateById(any(ChapterItemProgress.class));
    }

    @Test
    @DisplayName("作业提交-作业没挂章节任务点时什么都不做")
    void markAssignmentSubmitted_withoutItemDoesNothing() {
        when(itemMapper.selectOne(any())).thenReturn(null);

        component.markAssignmentSubmitted(STUDENT, 999L);

        verify(progressMapper, never()).insert(any(ChapterItemProgress.class));
        verify(progressMapper, never()).updateById(any(ChapterItemProgress.class));
    }

    @Test
    @DisplayName("作业提交-完成态回写失败不影响提交本身（异常被吞并记日志）")
    void markAssignmentSubmitted_swallowsFailure() {
        when(itemMapper.selectOne(any())).thenThrow(new IllegalStateException("db down"));

        assertDoesNotThrow(() -> component.markAssignmentSubmitted(STUDENT, 21L));
    }

    private CourseChapter publishedChapter() {
        CourseChapter chapter = new CourseChapter();
        chapter.setId(1L);
        chapter.setIsPublished(true);
        return chapter;
    }

    private ChapterItem item(String type, boolean taskPoint, Integer required) {
        ChapterItem item = new ChapterItem();
        item.setId(5L);
        item.setChapterId(1L);
        item.setCourseId(COURSE);
        item.setItemType(type);
        item.setIsTaskPoint(taskPoint);
        item.setRequiredValue(required);
        item.setIsPublished(true);
        when(manage.requireItem(5L)).thenReturn(item);
        return item;
    }

    /** 库里已有的进度行：锚点自洽——上次上报止，累计停留恰好等于当时允许的上限。 */
    private ChapterItemProgress existing(int dwellSeconds, int secondsAgo) {
        ChapterItemProgress progress = new ChapterItemProgress();
        LocalDateTime updatedAt = LocalDateTime.now().minusSeconds(secondsAgo);
        progress.setId(500L);
        progress.setStudentId(STUDENT);
        progress.setItemId(5L);
        progress.setCourseId(COURSE);
        progress.setChapterId(1L);
        progress.setWatchedSeconds(0);
        progress.setLastPosition(0);
        progress.setTotalDuration(0);
        progress.setCompleted(false);
        progress.setCreatedAt(updatedAt.minusMinutes(30));
        progress.setUpdatedAt(updatedAt);
        progress.setDwellSeconds(dwellSeconds);
        progress.setDwellAnchor(updatedAt.minusSeconds(Math.max(0, dwellSeconds - TOLERANCE)));
        return progress;
    }

    private ChapterItemProgressDTO dwell(int seconds) {
        ChapterItemProgressDTO dto = new ChapterItemProgressDTO();
        dto.setDwellSeconds(seconds);
        return dto;
    }

    private VideoLearningRecord watch(int watched, int total) {
        VideoLearningRecord record = new VideoLearningRecord();
        record.setWatchDuration(watched);
        record.setTotalDuration(total);
        record.setLastPosition(watched);
        return record;
    }

    /** 把内存行当库用：insert 落到 ref，之后 selectOne 取回同一行。 */
    private AtomicReference<ChapterItemProgress> persistOnInsert() {
        AtomicReference<ChapterItemProgress> row = new AtomicReference<>();
        doAnswer(invocation -> {
            row.set(invocation.getArgument(0));
            return 1;
        }).when(progressMapper).insert(any(ChapterItemProgress.class));
        when(progressMapper.selectOne(any())).thenAnswer(invocation -> row.get());
        return row;
    }

    private static void assertSecondsAgo(LocalDateTime time, long seconds, String message) {
        assertNotNull(time, message);
        long diff = Duration.between(time, LocalDateTime.now()).abs().toSeconds();
        assertTrue(diff >= seconds - 1 && diff <= seconds + 1, message + "，实际距现在 " + diff + " 秒");
    }

    @Test
    @DisplayName("图文停留-首次上报只记首报额度：一次塞 600 秒也只记 15 秒，完不成默认 60 秒的任务点")
    void forgedFirstHeartbeatEarnsOnlyFirstAllowance() {
        item(ChapterItem.TYPE_PAGE, true, null);
        when(progressMapper.selectOne(any())).thenReturn(null);

        Map<String, Object> state = component.report(STUDENT, COURSE, 5L, dwell(600));

        ArgumentCaptor<ChapterItemProgress> captor = ArgumentCaptor.forClass(ChapterItemProgress.class);
        verify(progressMapper).insert(captor.capture());
        assertEquals(ChapterItemProgressComponent.MAX_FIRST_DWELL_SECONDS, captor.getValue().getDwellSeconds());
        assertNotNull(captor.getValue().getDwellAnchor(), "首次上报必须落下计时锚点");
        assertEquals(false, state.get("completed"));
        verify(enrollmentService, never()).update(any());
    }

    @Test
    @DisplayName("学习时长-只把服务端认可的有效秒数写入 learning_records（伪造 600 秒只记 15 秒）")
    void recordsOnlyValidatedStudySeconds() {
        item(ChapterItem.TYPE_PAGE, true, null);
        when(progressMapper.selectOne(any())).thenReturn(null);

        component.report(STUDENT, COURSE, 5L, dwell(600));

        ArgumentCaptor<com.aicourse.learning.model.LearningRecord> captor =
                ArgumentCaptor.forClass(com.aicourse.learning.model.LearningRecord.class);
        verify(learningRecordService).save(captor.capture());
        com.aicourse.learning.model.LearningRecord record = captor.getValue();
        assertEquals(ChapterItemProgressComponent.MAX_FIRST_DWELL_SECONDS, record.getDuration(),
                "学习时长只认服务端入账后的增量，不是客户端上报值");
        assertEquals(STUDENT, record.getUserId());
        assertEquals(COURSE, record.getCourseId());
        assertEquals("view", record.getActionType());
        assertTrue(record.getMetadata() != null && record.getMetadata().contains("\"source\":\"task_point\""));
    }

    @Test
    @DisplayName("学习时长-同一任务点同一天累加进同一行，不按心跳逐条插表")
    void studyTimeAccumulatesIntoSingleDailyRow() {
        item(ChapterItem.TYPE_PAGE, true, null);
        when(progressMapper.selectOne(any())).thenReturn(null);
        com.aicourse.learning.model.LearningRecord existing = new com.aicourse.learning.model.LearningRecord();
        existing.setId(9L);
        existing.setDuration(30);
        when(learningRecordService.getOne(any(), eq(false))).thenReturn(existing);

        component.report(STUDENT, COURSE, 5L, dwell(600));

        assertEquals(30 + ChapterItemProgressComponent.MAX_FIRST_DWELL_SECONDS, existing.getDuration());
        verify(learningRecordService).updateById(existing);
        verify(learningRecordService, never()).save(any());
    }

    @Test
    @DisplayName("图文停留-连发心跳追不上真实时间：首报之后再怎么刷，停留都停在 15 秒")
    void repeatedHeartbeatsCannotOutrunRealTime() {
        item(ChapterItem.TYPE_PAGE, true, null);
        persistOnInsert();

        component.report(STUDENT, COURSE, 5L, dwell(600));
        component.report(STUDENT, COURSE, 5L, dwell(600));
        Map<String, Object> state = component.report(STUDENT, COURSE, 5L, dwell(600));

        assertEquals(ChapterItemProgressComponent.MAX_FIRST_DWELL_SECONDS, (int) state.get("dwellSeconds"),
                "容差以外的停留必须有真实时间流过才入账");
        assertEquals(false, state.get("completed"));
        verify(progressMapper, times(1)).insert(any(ChapterItemProgress.class));
        verify(enrollmentService, never()).update(any());
    }

    @Test
    @DisplayName("图文停留-增量按「距上次上报的真实秒数」与锚点余量双重封顶后累加")
    void dwellAccumulatesWithinRealTime() {
        item(ChapterItem.TYPE_PAGE, true, null);
        ChapterItemProgress progress = existing(10, 5);
        when(progressMapper.selectOne(any())).thenReturn(progress);

        component.report(STUDENT, COURSE, 5L, dwell(20));

        assertEquals(15, progress.getDwellSeconds(), "只应记下真实经过的 5 秒");
        assertFalse(progress.getCompleted());
        assertSecondsAgo(progress.getUpdatedAt(), 0, "上报时间应刷新为服务端当前时间");
        verify(progressMapper).updateById(progress);
    }

    @Test
    @DisplayName("图文停留-按 15 秒节奏连续上报，累计达到阈值即完成，并把课程进度回写为任务点完成比")
    void dwellCompletionRefreshesCourseProgress() {
        item(ChapterItem.TYPE_PAGE, true, null);
        ChapterItemProgress progress = existing(55, 20);
        when(progressMapper.selectOne(any())).thenReturn(progress);
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of(publishedChapter()));
        when(itemMapper.selectCount(any())).thenReturn(5L);
        when(progressMapper.selectCount(any())).thenReturn(1L);

        Map<String, Object> state = component.report(STUDENT, COURSE, 5L, dwell(20));

        assertTrue(progress.getCompleted());
        assertEquals(75, progress.getDwellSeconds());
        assertEquals(true, state.get("completed"));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaUpdateWrapper<CourseEnrollment>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(enrollmentService).update(captor.capture());
        assertTrue(captor.getValue().getSqlSet().contains("progress"), "应回写选课记录的课程进度");
        assertTrue(captor.getValue().getParamNameValuePairs().containsValue(BigDecimal.valueOf(20)),
                "1 / 5 个任务点完成 → 20%");
    }

    @Test
    @DisplayName("图文停留-中断 10 分钟后回来：只记首报额度，已累计的保留，计时重新起步")
    void afterInterruptionOnlyFirstAllowanceAndClockResets() {
        item(ChapterItem.TYPE_PAGE, true, null);
        ChapterItemProgress progress = existing(30, 600);
        when(progressMapper.selectOne(any())).thenReturn(progress);

        component.report(STUDENT, COURSE, 5L, dwell(600));
        assertEquals(45, progress.getDwellSeconds(), "30 秒旧账保留，本次只记 15 秒");
        assertSecondsAgo(progress.getDwellAnchor(), 45 - TOLERANCE, "锚点应重置为「当前累计恰好等于上限」");

        Map<String, Object> state = component.report(STUDENT, COURSE, 5L, dwell(600));
        assertEquals(45, state.get("dwellSeconds"), "重置锚点后立刻再刷拿不到任何秒数");
        assertEquals(false, state.get("completed"));
        verify(enrollmentService, never()).update(any());
    }

    @Test
    @DisplayName("图文停留-旧进度行没有锚点时按首次上报处理并补上锚点")
    void rowWithoutAnchorIsTreatedAsStart() {
        item(ChapterItem.TYPE_PAGE, true, null);
        ChapterItemProgress progress = existing(30, 5);
        progress.setDwellAnchor(null);
        when(progressMapper.selectOne(any())).thenReturn(progress);

        component.report(STUDENT, COURSE, 5L, dwell(600));

        assertEquals(45, progress.getDwellSeconds());
        assertNotNull(progress.getDwellAnchor());
    }

    @Test
    @DisplayName("不计任务点的图文-停留照常累计，但永不判完成")
    void nonTaskPointNeverCompletes() {
        item(ChapterItem.TYPE_PAGE, false, null);
        ChapterItemProgress progress = existing(500, 30);
        when(progressMapper.selectOne(any())).thenReturn(progress);

        Map<String, Object> state = component.report(STUDENT, COURSE, 5L, dwell(30));

        assertEquals(530, progress.getDwellSeconds());
        assertFalse(progress.getCompleted());
        assertEquals(false, state.get("completed"));
        verify(enrollmentService, never()).update(any(LambdaUpdateWrapper.class));
    }

    @Test
    @DisplayName("视频-有效观看达到阈值即完成，进度取服务端反拖拽累计值")
    void videoReachesThreshold() {
        ChapterItem video = item(ChapterItem.TYPE_VIDEO, true, 90);
        video.setResourceId(55L);
        when(progressMapper.selectOne(any())).thenReturn(null);
        when(videoLearningRecordService.updateProgress(eq(STUDENT), eq(55L), eq(95), eq(100), eq(1.0)))
                .thenReturn(watch(95, 100));
        ChapterItemProgressDTO dto = new ChapterItemProgressDTO();
        dto.setPosition(95);
        dto.setTotalDuration(100);

        Map<String, Object> state = component.report(STUDENT, COURSE, 5L, dto);

        ArgumentCaptor<ChapterItemProgress> captor = ArgumentCaptor.forClass(ChapterItemProgress.class);
        verify(progressMapper).insert(captor.capture());
        assertEquals(95, captor.getValue().getWatchedSeconds());
        assertEquals(100, captor.getValue().getTotalDuration());
        assertEquals(95, captor.getValue().getLastPosition());
        assertEquals(true, state.get("completed"));
    }

    @Test
    @DisplayName("视频-客户端谎报播放位置无效：完成只认服务端记录的有效观看时长")
    void videoCompletionIgnoresClientPosition() {
        ChapterItem video = item(ChapterItem.TYPE_VIDEO, true, 90);
        video.setResourceId(55L);
        when(progressMapper.selectOne(any())).thenReturn(null);
        when(videoLearningRecordService.updateProgress(any(), any(), any(), any(), any()))
                .thenReturn(watch(40, 100));
        ChapterItemProgressDTO dto = new ChapterItemProgressDTO();
        dto.setPosition(100);
        dto.setTotalDuration(100);
        dto.setEnded(true);

        Map<String, Object> state = component.report(STUDENT, COURSE, 5L, dto);

        assertEquals(false, state.get("completed"), "服务端只记到 40 秒有效观看，未达 90%");
        assertEquals(40, state.get("watchedSeconds"));
    }

    @Test
    @DisplayName("视频-阈值设为 100% 时须播放到结尾且有效观看不低于 90%")
    void videoAtFullPercentRequiresEnded() {
        ChapterItem video = item(ChapterItem.TYPE_VIDEO, true, 100);
        video.setResourceId(55L);
        when(progressMapper.selectOne(any())).thenReturn(null);
        when(videoLearningRecordService.updateProgress(any(), any(), any(), any(), any()))
                .thenReturn(watch(92, 100));
        ChapterItemProgressDTO notEnded = new ChapterItemProgressDTO();
        notEnded.setPosition(92);
        notEnded.setTotalDuration(100);
        assertEquals(false, component.report(STUDENT, COURSE, 5L, notEnded).get("completed"));

        ChapterItemProgressDTO ended = new ChapterItemProgressDTO();
        ended.setPosition(100);
        ended.setTotalDuration(100);
        ended.setEnded(true);
        assertEquals(true, component.report(STUDENT, COURSE, 5L, ended).get("completed"));
    }

    @Test
    @DisplayName("章节测验 / 作业-进度上报不改变完成态（以提交为准）")
    void submissionBasedItemsIgnoreProgressReport() {
        item(ChapterItem.TYPE_QUIZ, true, null);
        when(progressMapper.selectOne(any())).thenReturn(null);

        Map<String, Object> state = component.report(STUDENT, COURSE, 5L, dwell(600));

        assertEquals(false, state.get("completed"));
        verify(progressMapper, never()).selectCount(any());
    }

    @Test
    @DisplayName("访问前置-未选课 403；任务点或章节未发布 403，且不写任何进度")
    void accessChecks() {
        item(ChapterItem.TYPE_PAGE, true, null);
        when(enrollmentService.hasApprovedEnrollment(STUDENT, COURSE)).thenReturn(false);
        assertEquals(ApiCode.FORBIDDEN,
                assertThrows(BusinessException.class, () -> component.report(STUDENT, COURSE, 5L, dwell(5))).getCode());

        when(enrollmentService.hasApprovedEnrollment(STUDENT, COURSE)).thenReturn(true);
        ChapterItem draft = item(ChapterItem.TYPE_PAGE, true, null);
        draft.setIsPublished(false);
        assertEquals(ApiCode.FORBIDDEN,
                assertThrows(BusinessException.class, () -> component.report(STUDENT, COURSE, 5L, dwell(5))).getCode());

        draft.setIsPublished(true);
        CourseChapter hidden = new CourseChapter();
        hidden.setId(1L);
        hidden.setIsPublished(false);
        when(manage.requireChapter(1L)).thenReturn(hidden);
        assertEquals(ApiCode.FORBIDDEN,
                assertThrows(BusinessException.class, () -> component.report(STUDENT, COURSE, 5L, dwell(5))).getCode());

        verify(progressMapper, never()).insert(any(ChapterItemProgress.class));
        verify(progressMapper, never()).updateById(any(ChapterItemProgress.class));
    }

    @Test
    @DisplayName("访问前置-任务点属于别的课程时按不存在处理，不泄露任务点内容")
    void itemOfAnotherCourseIsNotFound() {
        ChapterItem foreign = item(ChapterItem.TYPE_PAGE, true, null);
        foreign.setCourseId(99L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> component.report(STUDENT, COURSE, 5L, dwell(5)));

        assertEquals(ApiCode.NOT_FOUND, ex.getCode());
        verify(progressMapper, never()).selectOne(any());
    }

    // ------------------------------------------------------------------ 边界与兜底

    @Test
    @DisplayName("视频-未上报播放位置、或任务点没有挂资料时，不更新观看进度但仍建进度行")
    void videoWithoutPositionOrResource() {
        ChapterItem video = item(ChapterItem.TYPE_VIDEO, true, 90);
        video.setResourceId(null);
        when(progressMapper.selectOne(any())).thenReturn(null);
        ChapterItemProgressDTO positioned = new ChapterItemProgressDTO();
        positioned.setPosition(10);

        Map<String, Object> none = component.report(STUDENT, COURSE, 5L, new ChapterItemProgressDTO());
        Map<String, Object> noResource = component.report(STUDENT, COURSE, 5L, positioned);

        assertEquals(false, none.get("completed"));
        assertEquals(0, noResource.get("watchedSeconds"));
        verify(videoLearningRecordService, never()).updateProgress(any(), any(), any(), any(), any());
        verify(progressMapper, times(2)).insert(any(ChapterItemProgress.class));
    }

    @Test
    @DisplayName("视频-服务端记录缺字段时按 0 处理；已完成的任务点保持完成且不重复回写课程进度")
    void videoToleratesSparseRecord() {
        ChapterItem video = item(ChapterItem.TYPE_VIDEO, true, 90);
        video.setResourceId(55L);
        ChapterItemProgress done = existing(0, 5);
        done.setCompleted(true);
        done.setTotalDuration(null);
        LocalDateTime completedAt = LocalDateTime.now().minusHours(1);
        done.setCompletedAt(completedAt);
        when(progressMapper.selectOne(any())).thenReturn(done);
        when(videoLearningRecordService.updateProgress(eq(STUDENT), eq(55L), eq(10), isNull(), eq(2.0)))
                .thenReturn(new VideoLearningRecord());
        ChapterItemProgressDTO dto = new ChapterItemProgressDTO();
        dto.setPosition(10);
        dto.setPlaybackSpeed(2.0);

        Map<String, Object> state = component.report(STUDENT, COURSE, 5L, dto);

        assertEquals(0, state.get("watchedSeconds"));
        assertEquals(0, state.get("lastPosition"));
        assertEquals(0, state.get("totalDuration"));
        assertEquals(true, state.get("completed"));
        assertEquals(completedAt, done.getCompletedAt(), "完成时间不被改写");
        verify(progressMapper).updateById(done);
        verify(enrollmentService, never()).update(any());
    }

    @Test
    @DisplayName("图文-未上报停留时长（null 或 0）不累计")
    void dwellWithoutReport() {
        item(ChapterItem.TYPE_PAGE, true, 120);
        ChapterItemProgress progress = existing(30, 5);
        when(progressMapper.selectOne(any())).thenReturn(progress);

        component.report(STUDENT, COURSE, 5L, new ChapterItemProgressDTO());
        ChapterItemProgressDTO zero = new ChapterItemProgressDTO();
        zero.setDwellSeconds(0);
        component.report(STUDENT, COURSE, 5L, zero);

        assertEquals(30, progress.getDwellSeconds());
        assertFalse(progress.getCompleted());
    }

    @Test
    @DisplayName("并发首报撞唯一键-转为更新已有行；找不到已有行则原样抛出")
    void firstReportUpsertOnDuplicateKey() {
        item(ChapterItem.TYPE_PAGE, true, null);
        ChapterItemProgress persisted = existing(20, 3);
        when(progressMapper.selectOne(any())).thenReturn(null, persisted);
        doThrow(new DuplicateKeyException("uk_chapter_item_progress"))
                .when(progressMapper).insert(any(ChapterItemProgress.class));

        component.report(STUDENT, COURSE, 5L, dwell(10));

        ArgumentCaptor<ChapterItemProgress> captor = ArgumentCaptor.forClass(ChapterItemProgress.class);
        verify(progressMapper).updateById(captor.capture());
        assertEquals(500L, captor.getValue().getId(), "沿用已存在那一行的 ID");

        when(progressMapper.selectOne(any())).thenReturn(null);
        assertThrows(DuplicateKeyException.class, () -> component.report(STUDENT, COURSE, 5L, dwell(10)));
    }

    @Test
    @DisplayName("章节测验提交-首次提交置完成，课程没有任务点时不回写进度；重复提交不再回写")
    void markQuizSubmitted() {
        ChapterItem quiz = item(ChapterItem.TYPE_QUIZ, true, null);
        when(progressMapper.selectOne(any())).thenReturn(null);
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of(publishedChapter()));
        when(itemMapper.selectCount(any())).thenReturn(0L);

        Map<String, Object> state = component.markQuizSubmitted(STUDENT, quiz);

        assertEquals(true, state.get("completed"));
        verify(progressMapper).insert(any(ChapterItemProgress.class));
        verify(enrollmentService, never()).update(any());

        ChapterItemProgress done = existing(0, 1);
        done.setCompleted(true);
        when(progressMapper.selectOne(any())).thenReturn(done);
        component.markQuizSubmitted(STUDENT, quiz);
        verify(progressMapper, never()).selectCount(any());
    }

    @Test
    @DisplayName("课程进度回写-没有已发布章节或读数异常时不写进度；百分比封顶 100")
    void refreshCourseProgressGuards() {
        item(ChapterItem.TYPE_PAGE, true, null);
        when(progressMapper.selectOne(any())).thenReturn(existing(55, 20));
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of());

        component.report(STUDENT, COURSE, 5L, dwell(20));
        verify(itemMapper, never()).selectCount(any());

        when(progressMapper.selectOne(any())).thenReturn(existing(55, 20));
        when(chapterService.list(any(Wrapper.class))).thenThrow(new IllegalStateException("db down"));
        Map<String, Object> state = component.report(STUDENT, COURSE, 5L, dwell(20));
        assertEquals(true, state.get("completed"), "回写失败不影响任务点完成本身");
        verify(enrollmentService, never()).update(any());

        when(progressMapper.selectOne(any())).thenReturn(existing(55, 20));
        when(chapterService.list(any(Wrapper.class))).thenReturn(List.of(publishedChapter()));
        when(itemMapper.selectCount(any())).thenReturn(2L);
        when(progressMapper.selectCount(any())).thenReturn(5L);
        component.report(STUDENT, COURSE, 5L, dwell(20));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LambdaUpdateWrapper<CourseEnrollment>> captor = ArgumentCaptor.forClass(LambdaUpdateWrapper.class);
        verify(enrollmentService).update(captor.capture());
        assertTrue(captor.getValue().getParamNameValuePairs().containsValue(BigDecimal.valueOf(100)));
    }

    @Test
    @DisplayName("访问前置-缺用户 / 课程 ID 403 且不查选课；没有进度行时状态按未完成给出")
    void nullIdsAndEmptyState() {
        assertEquals(ApiCode.FORBIDDEN, assertThrows(BusinessException.class,
                () -> component.assertApprovedStudent(null, COURSE)).getCode());
        assertEquals(ApiCode.FORBIDDEN, assertThrows(BusinessException.class,
                () -> component.assertApprovedStudent(STUDENT, null)).getCode());
        verify(enrollmentService, never()).hasApprovedEnrollment(any(), any());

        Map<String, Object> state = component.stateMap(null, item(ChapterItem.TYPE_PAGE, true, null));
        assertEquals(false, state.get("completed"));
        assertEquals(0, state.get("watchedSeconds"));
        assertNull(state.get("completedAt"));
    }
}
