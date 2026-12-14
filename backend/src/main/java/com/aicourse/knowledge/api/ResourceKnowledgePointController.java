package com.aicourse.knowledge.api;

import com.aicourse.knowledge.application.KnowledgePointResourceApplicationService;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.knowledge.api.dto.ResourceKnowledgePointBindDTO;
import com.aicourse.knowledge.api.vo.KnowledgeVOs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 资源 ↔ 知识点显式挂接（资源侧入口）。 */
@RestController
@RequestMapping("/resources/{resourceId}/knowledge-points")
@Tag(name = "资源知识点")
public class ResourceKnowledgePointController {

    private final KnowledgePointResourceApplicationService applicationService;

    public ResourceKnowledgePointController(
            KnowledgePointResourceApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    /** 教师查看资源挂了哪些知识点。 */
    @GetMapping
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "查询资源挂接知识点")
    public ApiResponse<List<KnowledgeVOs.PointVO>> list(@PathVariable Long resourceId,
                                                        Authentication auth) {
        return ApiResponse.success(applicationService.pointsOfResource(resourceId, auth));
    }

    /** 教师整组替换资源挂接知识点；空数组表示解绑全部。 */
    @PutMapping
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "整组替换资源挂接知识点")
    public ApiResponse<List<KnowledgeVOs.PointVO>> replace(
            @PathVariable Long resourceId,
            @Valid @RequestBody ResourceKnowledgePointBindDTO dto,
            Authentication auth) {
        return ApiResponse.success(
                applicationService.replaceForResource(resourceId, dto.getKnowledgePointIds(), auth));
    }
}
