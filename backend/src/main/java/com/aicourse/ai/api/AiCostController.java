package com.aicourse.ai.api;

import com.aicourse.ai.api.dto.AiModelPriceDTO;
import com.aicourse.ai.application.AiCostApplicationService;
import com.aicourse.ai.domain.AiModelPriceService;
import com.aicourse.ai.model.AiCostSummaryVO;
import com.aicourse.ai.model.AiModelPrice;
import com.aicourse.shared.security.AdminScopeGuard;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.shared.web.exception.BusinessException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * SC-07 成本与容量看板 + 模型单价维护。
 *
 * <p>成本读数是「实际 token × 管理员维护的单价」的估算，不是财务结算；院系管理员只能看本院口径。
 * 单价维护是全校配置，院系管理员不可改（否则各院各写一套价格，平台成本就没法比）。</p>
 */
@RestController
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "AI 成本与容量", description = "AI 调用成本估算、容量水位与模型单价维护")
public class AiCostController {

    private final AiCostApplicationService costApplicationService;
    private final AiModelPriceService priceService;
    private final AdminScopeGuard adminScopeGuard;

    public AiCostController(AiCostApplicationService costApplicationService,
                            AiModelPriceService priceService,
                            AdminScopeGuard adminScopeGuard) {
        this.costApplicationService = costApplicationService;
        this.priceService = priceService;
        this.adminScopeGuard = adminScopeGuard;
    }

    /**
     * 成本与容量看板（近 N 天成本 + 今日容量水位）。
     *
     * @param days 统计天数（默认 30，1–365 越界收敛）
     */
    @GetMapping("/admin/statistics/ai-cost")
    @Operation(summary = "AI 成本与容量", description = "按模型聚合 token 与估价；未配置单价的模型返回 null 并列入 unpricedModels")
    public ApiResponse<AiCostSummaryVO> cost(@RequestParam(defaultValue = "30") int days) {
        return ApiResponse.success(costApplicationService.summary(days));
    }

    /** 模型单价列表（全校配置，仅校级管理员可读写）。 */
    @GetMapping("/admin/ai-model-prices")
    @Operation(summary = "模型单价列表", description = "按模型名升序；院系管理员无权查看全校单价配置")
    public ApiResponse<List<AiModelPrice>> prices() {
        adminScopeGuard.assertSchoolOnly();
        return ApiResponse.success(priceService.listAll());
    }

    /** 新增或更新模型单价（按模型唯一）。 */
    @PostMapping("/admin/ai-model-prices")
    @Operation(summary = "维护模型单价", description = "按模型名 upsert；单价单位元/千 token，负值 400")
    public ApiResponse<AiModelPrice> upsertPrice(@Valid @RequestBody AiModelPriceDTO body,
                                                 Authentication auth) {
        adminScopeGuard.assertSchoolOnly();
        Long adminId = auth != null && auth.getPrincipal() instanceof Long id ? id : null;
        AiModelPrice saved = priceService.upsert(
                body.getModel(), body.getProvider(),
                body.getInputPer1k(), body.getOutputPer1k(),
                body.getCurrency(), adminId);
        return ApiResponse.success("已保存模型单价", saved);
    }

    /** 删除模型单价（删除后该模型重新列入未定价）。 */
    @DeleteMapping("/admin/ai-model-prices")
    @Operation(summary = "删除模型单价", description = "按模型名删除；不存在时 404")
    public ApiResponse<Map<String, Object>> removePrice(@RequestParam String model) {
        adminScopeGuard.assertSchoolOnly();
        if (!priceService.removeByModel(model)) {
            throw new BusinessException(ApiCode.NOT_FOUND, "该模型未配置单价：" + model);
        }
        return ApiResponse.success(Map.of("model", model, "removed", true));
    }
}