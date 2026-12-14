package com.aicourse.assessment.api;

import com.aicourse.assessment.application.QuestionKnowledgePointApplicationService;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.assessment.api.dto.QuestionKnowledgePointBindDTO;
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

/** 题目 ↔ 知识点显式绑定。 */
@RestController
@RequestMapping("/questions/{questionId}/knowledge-points")
@Tag(name = "题目知识点")
public class QuestionKnowledgePointController {

    private final QuestionKnowledgePointApplicationService applicationService;

    public QuestionKnowledgePointController(
            QuestionKnowledgePointApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    /** 查询题目显式绑定的知识点；教师/管理员可见。 */
    @GetMapping
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "查询题目绑定知识点")
    public ApiResponse<List<KnowledgeVOs.PointVO>> list(@PathVariable Long questionId,
                                                        Authentication auth) {
        return ApiResponse.success(applicationService.list(questionId, auth));
    }

    /** 教师整组替换题目知识点；空数组表示解绑全部。 */
    @PutMapping
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "整组替换题目知识点")
    public ApiResponse<List<KnowledgeVOs.PointVO>> replace(
            @PathVariable Long questionId,
            @Valid @RequestBody QuestionKnowledgePointBindDTO dto,
            Authentication auth) {
        return ApiResponse.success(
                applicationService.replace(questionId, dto.getKnowledgePointIds(), auth));
    }
}
