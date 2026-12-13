package com.aicourse.assessment.domain;

import com.aicourse.assessment.model.ExamPaper;
import com.aicourse.assessment.model.ExamQuestion;
import com.aicourse.assessment.model.command.AutoComposeDTO;
import com.aicourse.assessment.model.command.ExamQuestionBatchDTO;
import com.aicourse.assessment.model.ExamPaperDetailVO;
import com.aicourse.assessment.model.ExamPaperStatsVO;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;


/**
 * 考试试卷接口：相关业务逻辑入口，提供增删改查与编排能力。
 */
public interface ExamPaperService extends IService<ExamPaper> {

    /**
     * 更新试卷基础信息（PUT 更新路径专用）。
     * <p>状态字段白名单：status / isActive / creatorId 不允许经请求体透传，
     * 审核流转只能走 submitExamPaperForReview / approveExamPaper / rejectExamPaper 端点；
     * 显式传入 totalScore 时校验其与题目分值合计一致（卷面尚未配置题目时跳过校验，总分以教师申报值为准）。</p>
     * @param paperId 试卷ID
     * @param patch 待更新字段（置 null 的字段不更新）
     * @return 更新后的试卷
     */
    ExamPaper updateExamPaper(Long paperId, ExamPaper patch);

    /**
     * 获取试卷完整详情（含题目列表）
     * @param paperId 试卷ID
     * @return 试卷详情（包含题目信息）
     */
    ExamPaperDetailVO getExamPaperDetail(Long paperId);

    /**
     * 发布试卷（管理员直接发布：DRAFT/REJECTED/ARCHIVED → PUBLISHED）。
     * @param paperId 试卷ID
     */
    void publishExamPaper(Long paperId);

    /**
     * 提交审核（教师）：DRAFT/REJECTED → PENDING_REVIEW，学生仍不可见。
     * @param paperId 试卷ID
     */
    void submitExamPaperForReview(Long paperId);

    /**
     * 审核通过（管理员）：PENDING_REVIEW → PUBLISHED，并向选课学生推送通知。
     * @param paperId 试卷ID
     */
    void approveExamPaper(Long paperId);

    /**
     * 审核驳回（管理员）：PENDING_REVIEW → REJECTED，并向创建人发送通知。
     * @param paperId 试卷ID
     * @param reason 驳回原因（仅通知与日志，不落库）
     */
    void rejectExamPaper(Long paperId, String reason);

    /**
     * 归档试卷：PUBLISHED → ARCHIVED，幂等。
     * <p>已产生考试记录的试卷不允许物理删除（DELETE 返回 409），归档是 409 文案指定的出路：
     * 只撤出学生可见面（学生列表只筛 PUBLISHED），保留题目行、考试会话与监考记录。</p>
     * @param paperId 试卷ID
     */
    void archiveExamPaper(Long paperId);

    /**
     * 复制试卷
     * @param sourcePaperId 源试卷ID
     * @param newTitle 新试卷标题
     * @return 复制后的新试卷
     */
    ExamPaper copyExamPaper(Long sourcePaperId, String newTitle);

    /**
     * 获取试卷统计（题型分布、分值分布）
     * @param paperId 试卷ID
     * @return 统计数据
     */
    ExamPaperStatsVO getPaperStatistics(Long paperId);

    /**
     * 自动组卷：按题型数量和难度比例从题库随机抽取题目生成试卷
     * @param dto 组卷参数（课程ID、题型规则、难度比例、分值规则等）
     * @param creatorId 创建人ID
     * @return 生成的试卷
     */
    ExamPaper autoComposeExamPaper(AutoComposeDTO dto, Long creatorId);

    /**
     * 批量替换试卷题目（手动选题保存通道）。
     * <p>语义为批量替换：先清空该卷原有关联行，再按清单写入；points/orderIndex 缺省时自动补齐，
     * 并回填卷面 questionCount / totalScore（与自动组卷落库口径一致）。</p>
     * @param paperId 试卷ID
     * @param questions 题目清单（questionId 必填，points/orderIndex 可缺省）
     * @return 写入后的关联行列表
     */
    List<ExamQuestion> replaceExamQuestions(Long paperId, List<ExamQuestionBatchDTO.ExamQuestionItem> questions);

}
