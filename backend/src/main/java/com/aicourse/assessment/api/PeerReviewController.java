package com.aicourse.assessment.api;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.assessment.model.command.PeerReviewConfigDTO;
import com.aicourse.assessment.model.command.PeerReviewSubmitDTO;
import com.aicourse.assessment.domain.PeerReviewService;
import com.aicourse.assessment.model.PeerReviewVOs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 作业自评/互评（L0-05）：默认关闭，教师启用并配置权重后分配。 */
@RestController
@RequestMapping("/tasks/{taskId}/peer-review")
@Tag(name = "作业自评互评")
public class PeerReviewController {

    private final PeerReviewService peerReviewService;

    public PeerReviewController(PeerReviewService peerReviewService) {
        this.peerReviewService = peerReviewService;
    }

    @GetMapping("/config")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN','STUDENT')")
    @Operation(summary = "读取自评/互评配置")
    public ApiResponse<PeerReviewVOs.ConfigVO> config(@PathVariable Long taskId, Authentication auth) {
        return ApiResponse.success(peerReviewService.getConfig(taskId, auth));
    }

    @PutMapping("/config")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "保存自评/互评配置（默认关闭，权重合计不超过 100%）")
    public ApiResponse<PeerReviewVOs.ConfigVO> saveConfig(@PathVariable Long taskId,
                                                          @RequestBody PeerReviewConfigDTO dto,
                                                          Authentication auth) {
        return ApiResponse.success(peerReviewService.saveConfig(taskId, dto, auth));
    }

    @PostMapping("/generate")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "截止后按确定性种子分配自评/互评，排除本人")
    public ApiResponse<Integer> generate(@PathVariable Long taskId, Authentication auth) {
        return ApiResponse.success(peerReviewService.generate(taskId, auth));
    }

    @DeleteMapping
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "清空自评/互评配置与全部分派（已有提交评价时拒绝）")
    public ApiResponse<Integer> clear(@PathVariable Long taskId, Authentication auth) {
        return ApiResponse.success(peerReviewService.clear(taskId, auth));
    }

    @GetMapping("/assignments")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "教师查看全部分派与评价")
    public ApiResponse<List<PeerReviewVOs.AssignmentVO>> assignments(@PathVariable Long taskId,
                                                                     @RequestParam(required = false) String status,
                                                                     Authentication auth) {
        return ApiResponse.success(peerReviewService.listAssignments(taskId, status, auth));
    }

    @GetMapping("/flags")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "教师查看互评质量异常标记")
    public ApiResponse<List<PeerReviewVOs.FlagVO>> flags(@PathVariable Long taskId, Authentication auth) {
        return ApiResponse.success(peerReviewService.flags(taskId, auth));
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "形成性汇总：教师/自评/互评中位数与参与率，权重可复算")
    public ApiResponse<PeerReviewVOs.SummaryVO> summary(@PathVariable Long taskId, Authentication auth) {
        return ApiResponse.success(peerReviewService.summary(taskId, auth));
    }

    @PostMapping("/assignments/{assignmentId}/void")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "作废一条评价（必须填原因，汇总自动排除）")
    public ApiResponse<Void> voidAssignment(@PathVariable Long taskId, @PathVariable Long assignmentId,
                                            @RequestParam String reason, Authentication auth) {
        peerReviewService.voidAssignment(taskId, assignmentId, reason, auth);
        return ApiResponse.success(null);
    }

    @GetMapping("/my")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "学生查看分配给自己的评价（匿名，不返回作者）")
    public ApiResponse<List<PeerReviewVOs.AssignmentVO>> my(@PathVariable Long taskId, Authentication auth) {
        return ApiResponse.success(peerReviewService.listMine(taskId, auth));
    }

    @PostMapping("/assignments/{assignmentId}/submit")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "提交一条自评/互评")
    public ApiResponse<PeerReviewVOs.AssignmentVO> submit(@PathVariable Long taskId,
                                                          @PathVariable Long assignmentId,
                                                          @RequestBody PeerReviewSubmitDTO dto,
                                                          Authentication auth) {
        return ApiResponse.success(peerReviewService.submit(taskId, assignmentId, dto, auth));
    }
}
