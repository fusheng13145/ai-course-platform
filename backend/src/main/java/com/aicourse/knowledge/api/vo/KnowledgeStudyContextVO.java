package com.aicourse.knowledge.api.vo;
import com.aicourse.learning.model.MasteryVO;
import com.aicourse.storage.model.ResourceVOs;

import lombok.Data;

import java.util.List;

/**
 * 单个知识点的学习上下文。
 *
 * <p>把图谱节点进入学习闭环所需的信息一次聚合返回：教材证据、平台章节位置、
 * 本章资料、可练习题目数、当前学生掌握度、先修/后继关系，以及前端可执行的
 * 四个动作。教师/管理员读取时不返回任何学生的个人掌握度。</p>
 */
@Data
public class KnowledgeStudyContextVO {

    private Long courseId;
    private KnowledgeVOs.PointVO knowledgePoint;
    private String textbookEvidence;
    private Long chapterId;
    private String chapterTitle;
    private List<String> chapterPath = List.of();
    private List<ResourceVOs.ResourceVO> resources = List.of();
    private int practiceQuestionCount;
    private MasteryVO mastery;
    private List<KnowledgeVOs.PointVO> prerequisites = List.of();
    private List<KnowledgeVOs.PointVO> successors = List.of();
    private List<StudyActionVO> actions = List.of();

    /**
     * 学习动作。enabled 表示当前数据是否具备执行该动作的条件，而不是前端权限。
     */
    @Data
    public static class StudyActionVO {
        private String key;
        private String label;
        private boolean enabled;
        private String note;

        public StudyActionVO() {
        }

        public StudyActionVO(String key, String label, boolean enabled, String note) {
            this.key = key;
            this.label = label;
            this.enabled = enabled;
            this.note = note;
        }
    }
}
