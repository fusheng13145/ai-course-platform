package com.aicourse.knowledge.api;

import com.aicourse.application.knowledge.KnowledgePointResourceApplicationService;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.knowledge.api.dto.KnowledgePointResourceBindDTO;
import com.aicourse.knowledge.api.vo.KnowledgePointResourceBindVO;
import com.aicourse.storage.model.ResourceVOs;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 知识点 ↔ 课程资源显式挂接。 */
@RestController
@RequestMapping("/knowledge/points/{pointId}/resources")
@Tag(name = "知识点资源")
public class KnowledgePointResourceController {

    private final KnowledgePointResourceApplicationService applicationService;

    public KnowledgePointResourceController(KnowledgePointResourceApplicationService applicationService) {
        this.applicationService = applicationService;
    }

    /** 查询知识点挂接资源；学生只返回可见且未隐藏的资源。 */
    @GetMapping
    @Operation(summary = "查询知识点挂接的资源")
    public ApiResponse<List<ResourceVOs.ResourceVO>> list(@PathVariable Long pointId, Authentication auth) {
        return ApiResponse.success(applicationService.list(pointId, auth));
    }

    /** 教师批量绑定课程资源；重复绑定跳过。 */
    @PostMapping
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "批量绑定知识点资源")
    public ApiResponse<KnowledgePointResourceBindVO> bind(@PathVariable Long pointId,
                                                          @Valid @RequestBody KnowledgePointResourceBindDTO dto,
                                                          Authentication auth) {
        return ApiResponse.success(applicationService.bind(pointId, dto.getResourceIds(), auth));
    }

    /** 教师解绑单个资源；不存在时幂等成功。 */
    @DeleteMapping("/{resourceId}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "解绑知识点资源")
    public ApiResponse<Boolean> unbind(@PathVariable Long pointId,
                                       @PathVariable Long resourceId,
                                       Authentication auth) {
        return ApiResponse.success(applicationService.unbind(pointId, resourceId, auth));
    }

    /**
     * 教师批量解绑；返回实际删除的条数。
     *
     * <p>用 POST 而不是带 body 的 DELETE：DELETE 携带请求体在网关/代理层支持不一致，
     * 这里只做一次"删除指定集合"，语义上仍是幂等写操作，不必冒险走 DELETE-body。</p>
     */
    @PostMapping("/unbind")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "批量解绑知识点资源")
    public ApiResponse<Integer> unbindBatch(@PathVariable Long pointId,
                                            @Valid @RequestBody KnowledgePointResourceBindDTO dto,
                                            Authentication auth) {
        return ApiResponse.success(applicationService.unbindBatch(pointId, dto.getResourceIds(), auth));
    }
}
