package com.aicourse.learning.domain;

import com.aicourse.learning.model.QuestionPracticeResultVO;
import com.aicourse.learning.model.QuestionPracticeVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.springframework.security.core.Authentication;

/**
 * 学生题库练习服务（P0-A1）。
 * 所有入口都先做课程成员/教师归属/管理员作用域校验，再检查课程级刷题开关。
 */
public interface QuestionPracticeService {

    /**
     * 学生练习题目分页（不含答案与解析）。
     */
    Page<QuestionPracticeVO> listPracticeQuestions(Long courseId, String type, String difficulty,
                                                   long page, long size, Authentication auth);

    /**
     * 学生练习题目分页，可按知识点精确筛选。
     * 题目关联仍使用 {@code questions.knowledge_points} 的统一拆分/归一化口径，不做 JSON 子串匹配。
     */
    Page<QuestionPracticeVO> listPracticeQuestions(Long courseId, Long knowledgePointId,
                                                   String type, String difficulty,
                                                   long page, long size, Authentication auth);

    /**
     * 学生提交答案并即时判分；正确答案与解析只在此时返回。
     */
    QuestionPracticeResultVO checkAnswer(Long questionId, String answer, Authentication auth);

    /**
     * 学生提交指定知识点的练习答案。学生本人会写入 PRACTICE_ANSWER 学习记录，
     * 返回判分结果与该知识点最新掌握度。
     */
    QuestionPracticeResultVO checkAnswer(Long questionId, String answer, Long knowledgePointId,
                                         Authentication auth);

    /**
     * 校验某课程当前是否允许学生刷题。
     * 教师/管理员可读该课程时不要求开关；学生必须已选课且教师已开放。
     */
    void assertPracticeAllowed(Long courseId, Authentication auth);
}
