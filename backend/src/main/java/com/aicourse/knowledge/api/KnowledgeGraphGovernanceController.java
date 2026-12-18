package com.aicourse.knowledge.api;

import com.aicourse.knowledge.api.dto.GraphCandidateBatchImportDTO;
import com.aicourse.knowledge.api.dto.GraphCandidateReviewDTO;
import com.aicourse.knowledge.api.vo.GraphCandidateBatchVO;
import com.aicourse.knowledge.api.vo.GraphCandidateVO;
import com.aicourse.knowledge.domain.KnowledgeGraphGovernanceService;
import com.aicourse.shared.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 图谱候选隔离区审核接口（X-01-2；不直接写生产图与 Neo4j）。 */
@RestController
@RequestMapping("/knowledge/graph-candidates")
@Tag(name = "知识图谱-候选治理")
@PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
public class KnowledgeGraphGovernanceController {

    private final KnowledgeGraphGovernanceService governanceService;

    public KnowledgeGraphGovernanceController(KnowledgeGraphGovernanceService governanceService) {
        this.governanceService = governanceService;
    }

    @PostMapping("/batches")
    @Operation(summary = "导入候选批次到隔离区（同课程 batchKey 幂等）")
    public ApiResponse<GraphCandidateBatchVO> importBatch(@Valid @RequestBody GraphCandidateBatchImportDTO dto,
                                                          Authentication auth) {
        return ApiResponse.success("导入成功", governanceService.importBatch(dto, auth));
    }

    @GetMapping("/batches")
    @Operation(summary = "课程候选批次列表")
    public ApiResponse<List<GraphCandidateBatchVO>> listBatches(@RequestParam Long courseId, Authentication auth) {
        return ApiResponse.success(governanceService.listBatches(courseId, auth));
    }

    @GetMapping("/batches/{batchId}")
    @Operation(summary = "候选批次详情（含候选列表）")
    public ApiResponse<GraphCandidateBatchVO> getBatch(@PathVariable Long batchId, Authentication auth) {
        return ApiResponse.success(governanceService.getBatch(batchId, auth));
    }

    @PatchMapping("/candidates/{candidateId}/review")
    @Operation(summary = "审核单条候选：PENDING → APPROVED / REJECTED / MERGED")
    public ApiResponse<GraphCandidateVO> reviewCandidate(@PathVariable Long candidateId,
                                                         @Valid @RequestBody GraphCandidateReviewDTO dto,
                                                         Authentication auth) {
        return ApiResponse.success("审核成功", governanceService.reviewCandidate(candidateId, dto, auth));
    }
}