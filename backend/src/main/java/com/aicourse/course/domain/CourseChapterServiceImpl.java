package com.aicourse.course.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.domain.CourseCorpusChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.CourseChapterMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.course.domain.CourseService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;


/**
 * 课程章节服务实现：相关业务逻辑入口，提供增删改查与编排能力。
 */
@Service
public class CourseChapterServiceImpl extends ServiceImpl<CourseChapterMapper, CourseChapter> implements CourseChapterService {

    private static final Logger log = LoggerFactory.getLogger(CourseChapterServiceImpl.class);

    private final CourseService courseService;
    private final ApplicationEventPublisher eventPublisher;
    private final CourseCollaborationService collaborationService;

    public CourseChapterServiceImpl(CourseService courseService,
                                    ApplicationEventPublisher eventPublisher,
                                    CourseCollaborationService collaborationService) {
        this.courseService = courseService;
        this.eventPublisher = eventPublisher;
        this.collaborationService = collaborationService;
    }

    /**
     * 课程管理权限校验（语义与原 CourseChapterController.canManageCourse 一致）：
     * 管理员放行；否则课程必须存在且 operatorId 为授课教师或课程协作者（V80 / SC-09），
     * 否则抛「无权管理该课程」。
     *
     * <p>本类只承载章节写操作（增/改/删），因此在这里一并判「课程是否已结课归档」——
     * 归档课程不允许再调整章节结构，读面走 ChapterItemController 的 outline 不受影响。</p>
     */
    private void assertCanManageCourse(Long courseId, Long operatorId, boolean isAdmin) {
        Course course = courseService.getById(courseId);
        if (!isAdmin) {
            boolean editable = course != null
                    && (operatorId.equals(course.getTeacherId())
                    || collaborationService.isCollaborator(courseId, operatorId));
            if (!editable) {
                throw new BusinessException(ApiCode.FORBIDDEN, "无权管理该课程");
            }
        }
        if (course != null && course.getCompletedAt() != null) {
            CourseAccessControl.assertCourseNotArchived(course);
        }
    }


    /** 创建课程章节 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public CourseChapter createChapter(CourseChapter chapter, Long operatorId, boolean isAdmin) {
        log.info("创建课程章节");

        assertCanManageCourse(chapter.getCourseId(), operatorId, isAdmin);
        this.save(chapter);
        // 草稿章节未发布时不进入共享索引；已发布章节新增后需要把正文纳入语料。
        if (Boolean.TRUE.equals(chapter.getIsPublished())) {
            publishCorpusChanged(chapter.getCourseId(), "CHAPTER_CREATE");
        }
        return chapter;
    }


    /** 更新课程章节 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public CourseChapter updateChapter(Long id, CourseChapter chapter, Long operatorId, boolean isAdmin) {
        log.info("更新课程章节");

        CourseChapter existingChapter = this.getById(id);
        if (existingChapter == null) {
            throw new BusinessException("章节不存在");
        }
        assertCanManageCourse(existingChapter.getCourseId(), operatorId, isAdmin);
        chapter.setId(id);
        if (!this.updateById(chapter)) {
            throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, "章节更新失败");
        }
        CourseChapter updated = this.getById(id);
        if (corpusRelevantChange(existingChapter, updated)) {
            publishCorpusChanged(existingChapter.getCourseId(), "CHAPTER_UPDATE");
        }
        return updated;
    }


    /** 删除课程章节 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteChapter(Long id, Long operatorId, boolean isAdmin) {
        log.info("删除课程章节");

        CourseChapter existingChapter = this.getById(id);
        if (existingChapter == null) {
            throw new BusinessException("章节不存在");
        }
        assertCanManageCourse(existingChapter.getCourseId(), operatorId, isAdmin);
        this.removeById(id);
        // 删除可能让绑定该章节的资源变成不可见；无条件触发一次，提交后清理残留。
        publishCorpusChanged(existingChapter.getCourseId(), "CHAPTER_DELETE");
    }

    /**
     * 只有影响共享语料内容的字段变化才触发重建：发布状态、标题、正文、父章节。
     * 仅调整排序/时长不触发，避免无意义的引擎重建。
     */
    private boolean corpusRelevantChange(CourseChapter before, CourseChapter after) {
        if (after == null) {
            return true;
        }
        return !Objects.equals(before.getIsPublished(), after.getIsPublished())
                || !Objects.equals(before.getTitle(), after.getTitle())
                || !Objects.equals(before.getContent(), after.getContent())
                || !Objects.equals(before.getParentId(), after.getParentId());
    }

    private void publishCorpusChanged(Long courseId, String trigger) {
        if (courseId != null) {
            eventPublisher.publishEvent(new CourseCorpusChangedEvent(courseId, trigger));
        }
    }
}
