package com.aicourse.learning.model;

import com.aicourse.assessment.model.Question;
import com.aicourse.shared.persistence.JsonColumnNormalizer;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.List;

/**
 * 学生端练习题目投影。
 *
 * <p>只暴露作答必需的字段，{@code correctAnswers} 与 {@code explanation} 刻意不在此列：
 * 学生提交答案后由判分接口单独返回，避免题目列表一打开就泄露答案。</p>
 */
@Getter
@Setter
@Schema(description = "学生题库练习题目（不含答案与解析）")
public class QuestionPracticeVO {

    @Schema(description = "题目ID", example = "101")
    private Long id;

    @Schema(description = "所属课程ID", example = "1")
    private Long courseId;

    @Schema(description = "题目类型", example = "SINGLE_CHOICE")
    private String type;

    @Schema(description = "题干内容", example = "以下哪个是Java的基本数据类型？")
    private String content;

    @Schema(description = "选项列表", example = "[\"String\", \"Integer\", \"int\", \"Object\"]")
    private List<String> options;

    @Schema(description = "默认分值", example = "10")
    private BigDecimal score;

    @Schema(description = "难度等级", example = "MEDIUM")
    private String difficulty;

    @Schema(description = "关联知识点名称列表", example = "[\"函数\",\"闭包\"]")
    private List<String> knowledgePoints;

    /** 从题库实体投影：JSON 列先归一化为字符串列表，再交给前端渲染。 */
    public static QuestionPracticeVO from(Question question) {
        if (question == null) {
            return null;
        }
        QuestionPracticeVO vo = new QuestionPracticeVO();
        vo.setId(question.getId());
        vo.setCourseId(question.getCourseId());
        vo.setType(question.getType());
        vo.setContent(question.getContent());
        vo.setOptions(JsonColumnNormalizer.toStringList(question.getOptions()));
        vo.setScore(question.getScore());
        vo.setDifficulty(question.getDifficulty());
        vo.setKnowledgePoints(JsonColumnNormalizer.toStringList(question.getKnowledgePoints()));
        return vo;
    }
}
