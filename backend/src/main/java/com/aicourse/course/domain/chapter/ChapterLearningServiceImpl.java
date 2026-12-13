package com.aicourse.course.domain.chapter;

import com.aicourse.course.model.command.ChapterAnnotationSaveDTO;
import com.aicourse.course.model.command.ChapterItemProgressDTO;
import com.aicourse.course.model.command.ChapterItemReorderDTO;
import com.aicourse.course.model.command.ChapterItemSaveDTO;
import com.aicourse.course.model.command.ChapterQuizSubmitDTO;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.course.domain.chapter.ChapterLearningService;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.course.domain.chapter.ChapterAnnotationComponent;
import com.aicourse.course.domain.chapter.ChapterItemCompletionComponent;
import com.aicourse.course.domain.chapter.ChapterItemManageComponent;
import com.aicourse.course.domain.chapter.ChapterItemProgressComponent;
import com.aicourse.course.domain.chapter.ChapterItemReconcileComponent;
import com.aicourse.course.domain.chapter.ChapterItemViewComponent;
import com.aicourse.course.domain.chapter.ChapterOutlineComponent;
import com.aicourse.course.domain.chapter.ChapterQuizComponent;
import com.aicourse.course.model.ChapterItemCompletionDetailVO;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 章节任务点学习流门面：对账 / 大纲 / 编排 / 进度 / 测验 / 标注职责委托给协作者组件。
 * 事务边界落在各组件方法上，本类不做装配以外的逻辑。
 */
@Service
public class ChapterLearningServiceImpl implements ChapterLearningService {

    private final ChapterItemReconcileComponent reconcileComponent;
    private final ChapterOutlineComponent outlineComponent;
    private final ChapterItemViewComponent view;
    private final ChapterItemManageComponent manageComponent;
    private final ChapterItemProgressComponent progressComponent;
    private final ChapterQuizComponent quizComponent;
    private final ChapterAnnotationComponent annotationComponent;
    private final ChapterItemCompletionComponent completionComponent;
    private final CourseChapterService chapterService;

    public ChapterLearningServiceImpl(ChapterItemReconcileComponent reconcileComponent,
                                      ChapterOutlineComponent outlineComponent,
                                      ChapterItemViewComponent view,
                                      ChapterItemManageComponent manageComponent,
                                      ChapterItemProgressComponent progressComponent,
                                      ChapterQuizComponent quizComponent,
                                      ChapterAnnotationComponent annotationComponent,
                                      ChapterItemCompletionComponent completionComponent,
                                      CourseChapterService chapterService) {
        this.reconcileComponent = reconcileComponent;
        this.outlineComponent = outlineComponent;
        this.view = view;
        this.manageComponent = manageComponent;
        this.progressComponent = progressComponent;
        this.quizComponent = quizComponent;
        this.annotationComponent = annotationComponent;
        this.completionComponent = completionComponent;
        this.chapterService = chapterService;
    }

    @Override
    public void reconcile(Long courseId) {
        reconcileComponent.reconcileCourse(courseId);
    }

    @Override
    public Map<String, Object> teacherOutline(Long courseId) {
        return outlineComponent.teacherOutline(courseId);
    }

    @Override
    public void assertStudentReadable(Long userId, Long courseId) {
        outlineComponent.assertStudentReadable(userId, courseId);
    }

    @Override
    public Map<String, Object> studentOutline(Long userId, Long courseId) {
        return outlineComponent.studentOutline(userId, courseId);
    }

    @Override
    public Map<String, Object> chapterItems(Long chapterId, boolean studentView, Long userId) {
        if (studentView) {
            CourseChapter chapter = chapterService.getById(chapterId);
            outlineComponent.assertChapterUnlocked(userId,
                    chapter == null ? null : chapter.getCourseId(), chapterId);
        }
        return outlineComponent.chapterItems(chapterId, studentView, userId);
    }

    @Override
    public Map<String, Object> createItem(Long chapterId, ChapterItemSaveDTO dto, Authentication auth) {
        return itemView(manageComponent.create(chapterId, dto, auth));
    }

    @Override
    public Map<String, Object> updateItem(Long itemId, ChapterItemSaveDTO dto, Authentication auth) {
        return itemView(manageComponent.update(itemId, dto, auth));
    }

    @Override
    public void deleteItem(Long itemId, Authentication auth) {
        manageComponent.delete(itemId, auth);
    }

    @Override
    public void reorderItems(Long chapterId, ChapterItemReorderDTO dto, Authentication auth) {
        manageComponent.reorder(chapterId, dto, auth);
    }

    @Override
    public Map<String, Object> reportProgress(Long userId, Long courseId, Long itemId, ChapterItemProgressDTO dto) {
        assertItemUnlocked(userId, courseId, itemId);
        return progressComponent.report(userId, courseId, itemId, dto);
    }

    @Override
    public Map<String, Object> getQuiz(Long userId, Long courseId, Long itemId) {
        assertItemUnlocked(userId, courseId, itemId);
        return quizComponent.getForStudent(userId, courseId, itemId);
    }

    @Override
    public Map<String, Object> submitQuiz(Long userId, Long courseId, Long itemId, ChapterQuizSubmitDTO dto) {
        assertItemUnlocked(userId, courseId, itemId);
        return quizComponent.submit(userId, courseId, itemId, dto);
    }

    @Override
    public Map<String, Object> getQuizAttempt(Long userId, Long courseId, Long itemId, Long attemptId) {
        assertItemUnlocked(userId, courseId, itemId);
        return quizComponent.getAttempt(userId, courseId, itemId, attemptId);
    }

    @Override
    public List<Map<String, Object>> listAnnotations(Long userId, Long courseId, Long chapterId) {
        outlineComponent.assertChapterUnlocked(userId, courseId, chapterId);
        return annotationComponent.list(userId, courseId, chapterId);
    }

    @Override
    public Map<String, Object> addAnnotation(Long userId, Long courseId, Long itemId,
                                             ChapterAnnotationSaveDTO dto) {
        assertItemUnlocked(userId, courseId, itemId);
        return annotationComponent.add(userId, courseId, itemId, dto);
    }

    @Override
    public void deleteAnnotation(Long userId, Long annotationId) {
        annotationComponent.delete(userId, annotationId);
    }

    @Override
    public ChapterItemCompletionDetailVO completionDetail(Long itemId, String status,
                                                         Authentication auth) {
        return completionComponent.detail(itemId, status, auth);
    }

    /**
     * 学生任务点入口的顺序解锁校验（L0-03）：由任务点反查所属章节，再交大纲协作者判定锁态。
     * 章节不存在时 requireItem 会抛 404；这里不吞异常，避免绕过锁态。
     */
    private void assertItemUnlocked(Long userId, Long courseId, Long itemId) {
        if (itemId == null) {
            return;
        }
        ChapterItem item = manageComponent.requireItem(itemId);
        outlineComponent.assertChapterUnlocked(userId, courseId, item.getChapterId());
    }

    /** 写接口的回显：带正文与引用信息，供编辑器直接回填。 */
    private Map<String, Object> itemView(ChapterItem item) {
        return view.toMap(item, view.resolve(List.of(item), true), true);
    }
}
