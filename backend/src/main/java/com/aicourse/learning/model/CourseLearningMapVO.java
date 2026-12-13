package com.aicourse.learning.model;

import com.aicourse.course.model.TaskVO;
import com.aicourse.storage.model.ResourceVOs;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 课程学习地图：把「章节、知识点、资料、作业、考试」装进同一份课程级读数，
 * 供前端在章节工作台与图谱节点详情里做一次加载、多处复用。
 *
 * <p>章节的 knowledgePointIds 来自 chapter_knowledge_points；knowledgeChapterIds
 * 是该章节关联知识点向上归到的 CHAPTER 节点。图谱按章节聚焦时以这两个集合为桥，
 * 不再靠标题字符串匹配。</p>
 */
@Data
public class CourseLearningMapVO {

    private Long courseId;

    /** 课程章节（含子章节），按 orderIndex 升序。 */
    private List<ChapterLearning> chapters;

    /** 课程全部资源；chapterId 为空表示尚未归入章节。 */
    private List<ResourceVOs.ResourceVO> resources;

    /** 课程全部作业任务；chapterId 为空表示课程级作业。 */
    private List<TaskVO> tasks;

    /** 课程级考试（试卷没有章节字段，统一归到课程层）。 */
    private List<ExamBrief> exams;

    @Data
    public static class ChapterLearning {
        private Long id;
        private String title;
        private Long parentId;
        private Integer orderIndex;
        private Boolean isPublished;
        private List<Long> knowledgePointIds;
        private List<Long> knowledgeChapterIds;
        private Integer resourceCount;
        private Integer taskCount;
    }

    @Data
    public static class ExamBrief {
        private Long id;
        private String title;
        private String status;
        private LocalDateTime startTime;
        private LocalDateTime endTime;
        private BigDecimal totalScore;
        private Integer duration;
        private Integer questionCount;
    }
}
