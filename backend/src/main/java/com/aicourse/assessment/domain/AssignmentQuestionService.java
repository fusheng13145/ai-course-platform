package com.aicourse.assessment.domain;

import com.aicourse.assessment.domain.submission.AssignmentQuestionComponent;
import com.aicourse.assessment.model.Submission;
import com.aicourse.course.model.Task;

import java.util.List;
import java.util.Map;

/**
 * 作业题目化的服务层契约。
 *
 * <p><b>为什么是接口</b>：实现 {@code service.component.assignment.AssignmentQuestionComponent}
 * 属于领域内部组件，用例层（{@code application.submission}）按架构护栏不得直接依赖
 * {@code service.component..}（见 {@code ArchitectureTest#submissionApplicationShouldNotTouchDomainComponents}：
 * 提交锁的释放挂在门面事务边界上，用例层直连组件会把事务与锁的边界打散）。
 * 因此这里只暴露一条窄契约：取挂题、取主观题文本、判分并回写，实现细节留在组件内。</p>
 */
public interface AssignmentQuestionService {

    /** 作业挂题ID（JSON 有序数组）；未挂题或载荷损坏时返回空列表。 */
    List<Long> questionIdsOf(Task task);

    /** 主观题作答文本（按题号顺序拼接）；没有主观题作答时返回 null。 */
    String subjectiveText(Task task, Map<Long, String> answers);

    /**
     * 判分并回写到提交记录的 {@code submission_data}。
     *
     * <p>客观题直接定分，含主观题时只记客观题得分，总分留给教师终审。</p>
     */
    void gradeAndApply(Task task, Long studentId, Map<Long, String> answers, Submission submission);
}
