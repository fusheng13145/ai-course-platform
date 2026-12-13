package com.aicourse.course.domain.chapter;

import com.aicourse.course.model.command.ChapterAnnotationSaveDTO;
import com.aicourse.course.model.command.ChapterItemProgressDTO;
import com.aicourse.course.model.command.ChapterItemReorderDTO;
import com.aicourse.course.model.command.ChapterItemSaveDTO;
import com.aicourse.course.model.command.ChapterQuizSubmitDTO;
import com.aicourse.course.model.ChapterItemCompletionDetailVO;
import org.springframework.security.core.Authentication;

import java.util.List;
import java.util.Map;

/**
 * 章节任务点学习流（V46）：章节 → 任务点 → 完成度 → 章节测验。
 *
 * <p>教师端负责编排任务点与查看完成情况；学生端沿目录进入章节学习页，逐个完成任务点。
 * 出参统一为 Map（与既有章节树接口同形），角色相关的字段由各协作者追加。</p>
 */
public interface ChapterLearningService {

    /** 读取前对账：把旧的章节绑定补齐到任务点表（幂等，无差异时零写入）。 */
    void reconcile(Long courseId);

    /** 教师 / 管理员视角的课程大纲：全部章节 + 任务点 + 班级完成人数。 */
    Map<String, Object> teacherOutline(Long courseId);

    /** 学生可读判定：已审批选课，或课程仍开放可见。 */
    void assertStudentReadable(Long userId, Long courseId);

    /** 学生视角的课程大纲：已发布章节 + 可见任务点 + 本人完成态。 */
    Map<String, Object> studentOutline(Long userId, Long courseId);

    /** 章节学习页数据；{@code studentView} 为真时附带本人进度，否则附带完成人数。 */
    Map<String, Object> chapterItems(Long chapterId, boolean studentView, Long userId);

    Map<String, Object> createItem(Long chapterId, ChapterItemSaveDTO dto, Authentication auth);

    Map<String, Object> updateItem(Long itemId, ChapterItemSaveDTO dto, Authentication auth);

    void deleteItem(Long itemId, Authentication auth);

    void reorderItems(Long chapterId, ChapterItemReorderDTO dto, Authentication auth);

    /** 学生进度上报（视频心跳 / 图文文档停留）。 */
    Map<String, Object> reportProgress(Long userId, Long courseId, Long itemId, ChapterItemProgressDTO dto);

    /** 章节测验取题（不含答案）与作答概况。 */
    Map<String, Object> getQuiz(Long userId, Long courseId, Long itemId);

    /** 章节测验提交判分。 */
    Map<String, Object> submitQuiz(Long userId, Long courseId, Long itemId, ChapterQuizSubmitDTO dto);

    /** 回看某一次作答。 */
    Map<String, Object> getQuizAttempt(Long userId, Long courseId, Long itemId, Long attemptId);

    List<Map<String, Object>> listAnnotations(Long userId, Long courseId, Long chapterId);

    Map<String, Object> addAnnotation(Long userId, Long courseId, Long itemId, ChapterAnnotationSaveDTO dto);

    void deleteAnnotation(Long userId, Long annotationId);

    /** 教师侧任务点完成明细；{@code status} 只筛名单行，汇总仍为全班口径。 */
    ChapterItemCompletionDetailVO completionDetail(Long itemId, String status, Authentication auth);
}
