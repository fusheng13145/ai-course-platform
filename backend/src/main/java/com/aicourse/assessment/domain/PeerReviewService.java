package com.aicourse.assessment.domain;

import com.aicourse.assessment.model.command.PeerReviewConfigDTO;
import com.aicourse.assessment.model.command.PeerReviewSubmitDTO;
import com.aicourse.assessment.model.PeerReviewVOs;
import org.springframework.security.core.Authentication;

import java.util.List;

/** 作业自评/互评（L0-05）：默认关闭，教师启用并配置权重后分配。 */
public interface PeerReviewService {

    PeerReviewVOs.ConfigVO getConfig(Long taskId, Authentication auth);

    PeerReviewVOs.ConfigVO saveConfig(Long taskId, PeerReviewConfigDTO dto, Authentication auth);

    int generate(Long taskId, Authentication auth);

    /** 清空配置与全部分派（存在已提交评价时拒绝；用于重配或测试清理）。 */
    int clear(Long taskId, Authentication auth);

    List<PeerReviewVOs.AssignmentVO> listAssignments(Long taskId, String status, Authentication auth);

    List<PeerReviewVOs.AssignmentVO> listMine(Long taskId, Authentication auth);

    PeerReviewVOs.AssignmentVO submit(Long taskId, Long assignmentId, PeerReviewSubmitDTO dto,
                                      Authentication auth);

    void voidAssignment(Long taskId, Long assignmentId, String reason, Authentication auth);

    PeerReviewVOs.SummaryVO summary(Long taskId, Authentication auth);

    List<PeerReviewVOs.FlagVO> flags(Long taskId, Authentication auth);
}
