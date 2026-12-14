package com.aicourse.assessment.application;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.QuestionAccessSupport;
import com.aicourse.assessment.domain.question.QuestionUsageComponent;
import com.aicourse.assessment.domain.question.QuestionVersionComponent;
import com.aicourse.assessment.model.QuestionUsagesVO;
import com.aicourse.assessment.model.QuestionVersionVO;
import com.aicourse.assessment.model.TeacherQuestionVO;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 题目追溯应用服务（L1-07）：把「引用反查 + 版本快照」组合成控制器可直接使用的用例。
 *
 * <p>控制器只接触本类（application 层），不直接依赖 service.component；版本写入时机也集中在这里，
 * 避免创建 / 修改 / 复制 / 恢复各写一份。</p>
 */
@Service
public class QuestionTraceApplicationService {

    private final QuestionAccessSupport questionAccessSupport;
    private final QuestionUsageComponent usageComponent;
    private final QuestionVersionComponent versionComponent;

    public QuestionTraceApplicationService(QuestionAccessSupport questionAccessSupport,
                                           QuestionUsageComponent usageComponent,
                                           QuestionVersionComponent versionComponent) {
        this.questionAccessSupport = questionAccessSupport;
        this.usageComponent = usageComponent;
        this.versionComponent = versionComponent;
    }

    /** 引用面：作业 / 章节测验 / 试卷。 */
    public QuestionUsagesVO usages(Long questionId, Authentication auth) {
        return usageComponent.usages(questionId, auth);
    }

    /** 版本列表（新 → 旧）。 */
    public List<QuestionVersionVO> versions(Long questionId, Authentication auth) {
        return versionComponent.versions(questionId, auth);
    }

    /** 按版本还原；返回还原后的题目。 */
    public TeacherQuestionVO restore(Long questionId, Integer versionNo, Authentication auth) {
        return TeacherQuestionVO.from(versionComponent.restore(questionId, versionNo, auth));
    }

    /** 创建 / 复制成功后的首版快照。 */
    public void recordAfterWrite(Long questionId, Authentication auth) {
        versionComponent.recordAfterWrite(questionId, auth);
    }

    /** 修改前的基线：没有任何历史时先把改前状态补成 v1。 */
    public void ensureBaseline(Long questionId, Authentication auth) {
        versionComponent.ensureBaseline(questionId, auth);
    }

    /**
     * 删除前的影响面闸：被引用时直接 400，并给出「作业 a / 章节测验 b / 试卷 c」的分解。
     * 硬删题目会级联删掉试卷组题行，等于让已发布试卷静默少题，所以这里必须拦。
     */
    public void assertDeletable(Long questionId) {
        questionAccessSupport.requireQuestion(questionId);
        QuestionUsagesVO usages = usageComponent.collect(questionId);
        if (usages.total() > 0) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "该题仍被引用（作业 " + usages.taskCount()
                    + " / 章节测验 " + usages.chapterQuizCount() + " / 试卷 " + usages.examPaperCount()
                    + "），请先解除引用后再删除");
        }
    }
}
