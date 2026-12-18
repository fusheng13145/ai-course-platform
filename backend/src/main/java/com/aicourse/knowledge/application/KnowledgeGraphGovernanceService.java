package com.aicourse.knowledge.application;

import com.aicourse.knowledge.api.dto.GraphCandidateBatchImportDTO;
import com.aicourse.knowledge.api.dto.GraphCandidateReviewDTO;
import com.aicourse.knowledge.api.vo.GraphCandidateBatchVO;
import com.aicourse.knowledge.api.vo.GraphCandidateVO;
import org.springframework.security.core.Authentication;

import java.util.List;

/** 图谱候选隔离区导入与教师审核状态机。 */
public interface KnowledgeGraphGovernanceService {

    GraphCandidateBatchVO importBatch(GraphCandidateBatchImportDTO dto, Authentication auth);

    List<GraphCandidateBatchVO> listBatches(Long courseId, Authentication auth);

    GraphCandidateBatchVO getBatch(Long batchId, Authentication auth);

    GraphCandidateVO reviewCandidate(Long candidateId, GraphCandidateReviewDTO dto, Authentication auth);
}