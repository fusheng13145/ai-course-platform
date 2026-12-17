package com.aicourse.assessment.domain;

import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.model.QuestionBankStatisticsVO;
import com.aicourse.assessment.model.QuestionStatsVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.List;
import java.util.Map;

/**
 * 题库题目服务接口
 * 提供题目创建、AI生成、审核、搜索、统计等核心功能
 */
public interface QuestionService extends com.baomidou.mybatisplus.extension.service.IService<Question> {

    /**
     * 创建题目（含知识点关联处理）
     * @param question 题目信息
     * @return 创建后的题目
     */
    Question createQuestion(Question question);

    /**
     * 更新题目（统一入口，负责失效题库列表与详情缓存）。
     * @param question 题目信息（必须带 id）
     * @return 是否更新成功
     */
    boolean updateQuestion(Question question);

    /**
     * 删除题目（统一入口，负责失效题库列表与详情缓存）。
     * @param id 题目 ID
     * @return 是否删除成功
     */
    boolean deleteQuestion(Long id);

    /**
     * AI生成题目（对接AIService）
     * @param courseId 课程ID
     * @param type 题目类型
     * @param difficulty 难度等级
     * @param knowledgePointNames 知识点名称
     * @return 生成的题目
     */
    Question generateByAI(Long courseId, String type, String difficulty, String knowledgePointNames);

    /**
     * 题目审核
     * @param questionId 题目ID
     * @param approved 是否通过审核
     */
    void reviewQuestion(Long questionId, boolean approved);

    /** 带审核意见与审核人的审核（D-03 审核流）。 */
    Question reviewQuestion(Long questionId, boolean approved, String note, Long reviewerId);

    /** 提交审核：DRAFT / REJECTED -> PENDING。 */
    Question submitReview(Long questionId, Long actorId);

    /** 跨课程迁移：复制题目到目标课程（草稿态），并保留来源题ID与显式知识点绑定。 */
    Question migrateQuestion(Long sourceQuestionId, Long targetCourseId, Long operatorId);

    /**
     * 复制题目（创建变式题）
     * @param sourceQuestionId 源题目ID
     * @return 复制后的新题目
     */
    Question copyQuestion(Long sourceQuestionId);

    /**
     * 智能搜索（全文检索+筛选）
     * @param courseId 课程ID（可选）
     * @param type 题目类型（可选）
     * @param difficulty 难度等级（可选）
     * @param keyword 关键词（模糊匹配题干）
     * @param page 页码
     * @param size 每页大小
     * @return 分页题目列表
     */
    Page<Question> searchQuestions(Long courseId, String type, String difficulty, String keyword, int page, int size);

    /**
     * 智能搜索（按可读课程集合收口）。
     * @param readableCourseIds null 表示不限制（校级管理员）；空集合表示无可见课程
     */
    Page<Question> searchQuestions(Long courseId, String type, String difficulty, String keyword,
                                   int page, int size, List<Long> readableCourseIds);

    /**
     * 获取题目详情（含选项解析后的结构化数据）
     * @param questionId 题目ID
     * @return 题目详情Map
     */
    Map<String, Object> getQuestionDetail(Long questionId);

    /**
     * 随机抽取题目（用于组卷）
     * @param courseId 课程ID
     * @param type 题目类型（可选）
     * @param difficulty 难度等级（可选）
     * @param count 抽取数量
     * @return 题目列表
     */
    List<Question> randomSelect(Long courseId, String type, String difficulty, int count);

    /**
     * 按知识点获取题目
     * @param knowledgePointId 知识点ID
     * @return 题目列表
     */
    List<Question> getByKnowledgePoint(Long knowledgePointId);

    /**
     * 更新正确率（批阅后回调）；题目不存在时抛业务异常。
     * @param questionId 题目ID
     * @param isCorrect 本次是否正确
     */
    void updateCorrectRate(Long questionId, boolean isCorrect);

    /**
     * 作答统计（最佳努力）：使用次数 +1、正确率重算。
     *
     * <p>供判分链路调用（章节测验 / 题库练习 / 题目化作业 / 考试自动阅卷）。
     * 统计是派生读数，<b>不应影响判分主流程</b>：题目已被停用或删除时静默跳过，
     * 写库异常只记告警。</p>
     *
     * <p><b>调用方须保证一次作答只记一次</b>：本方法不做幂等去重，
     * 重复调用会重复累计使用次数。</p>
     *
     * @param questionId 题目ID
     * @param correct    本次是否答对
     */
    void recordAnswerStats(Long questionId, boolean correct);

    /**
     * 获取题目使用统计
     * @param questionId 题目ID
     * @return 统计信息
     */
    QuestionStatsVO getQuestionStats(Long questionId);

    /**
     * 题库总览统计（总数 + 今日新增）。
     * @return 统计结果
     */
    QuestionBankStatisticsVO getBankStatistics();

    /**
     * 题库总览统计（按可读课程集合收口）；null 表示不限制（校级管理员）。
     */
    QuestionBankStatisticsVO getBankStatistics(List<Long> readableCourseIds);

    /**
     * 获取易错题TOP N
     * @param courseId 课程ID
     * @param limit 返回数量
     * @return 易错题列表
     */
    List<Question> getErrorProneQuestions(Long courseId, int limit);

    /**
     * 获取易错题TOP N（按可读课程集合收口）；null 表示不限制（校级管理员）。
     */
    List<Question> getErrorProneQuestions(Long courseId, int limit, List<Long> readableCourseIds);

    /**
     * AI批量生成题目
     * @param courseId 课程ID
     * @param type 题目类型
     * @param difficulty 难度等级
     * @param knowledgePointNames 知识点名称（逗号分隔）
     * @param count 生成数量
     * @param createdBy 创建者ID
     * @return 生成的题目列表
     */
    List<Question> generateBatchByAI(Long courseId, String type, String difficulty,
                                     String knowledgePointNames, int count, Long createdBy);

    /**
     * 批量导入题目
     * @param questions 题目列表
     * @param createdBy 创建者ID
     * @return 成功导入数量
     */
    int batchImport(List<Question> questions, Long createdBy);
}

