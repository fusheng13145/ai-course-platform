package com.aicourse.ai.application;

import com.aicourse.ai.domain.AiModelPriceService;
import com.aicourse.ai.domain.AiQuotaService;
import com.aicourse.ai.infrastructure.AiCallLogMapper;
import com.aicourse.ai.model.AiCapacityRow;
import com.aicourse.ai.model.AiCostCapacityVO;
import com.aicourse.ai.model.AiCostSummaryVO;
import com.aicourse.ai.model.AiDailyCostVO;
import com.aicourse.ai.model.AiModelCostRow;
import com.aicourse.ai.model.AiModelCostVO;
import com.aicourse.ai.model.AiModelDayRow;
import com.aicourse.ai.model.AiModelPrice;
import com.aicourse.shared.security.AdminScopeGuard;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * SC-07 成本与容量看板：把 {@code ai_call_logs} 的 token 事实与管理员维护的单价合成成本读数。
 *
 * <p><b>为什么成本不是「写死的金额」：</b>模型价格会变、同一平台也会多模型并存，
 * 因此单价由 {@code ai_model_prices} 维护，接口每次按「实际 token × 当前单价」现算；
 * 未配置单价的模型返回 {@code estimatedCost=null} 并列入 {@code unpricedModels}，
 * 不用 0 冒充免费，也不把 token 数包装成金额。</p>
 *
 * <p>院系管理员自动收敛到本院口径（内连接课程），与既有 AI 用量接口一致；
 * 平台级调用（{@code course_id IS NULL}）不出现在院系视图中。</p>
 */
@Service
public class AiCostApplicationService {

    private static final String COLLECTION_NOTE =
            "仅统计 2026-10-13 埋点上线后的调用，历史数据不可回填；成本为按当前单价的估算值，不是财务结算数据";

    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);

    private final AiCallLogMapper callLogMapper;
    private final AiModelPriceService priceService;
    private final AiQuotaService quotaService;
    private final AdminScopeGuard adminScopeGuard;

    public AiCostApplicationService(AiCallLogMapper callLogMapper,
                                    AiModelPriceService priceService,
                                    AiQuotaService quotaService,
                                    AdminScopeGuard adminScopeGuard) {
        this.callLogMapper = callLogMapper;
        this.priceService = priceService;
        this.quotaService = quotaService;
        this.adminScopeGuard = adminScopeGuard;
    }

    /**
     * 成本与容量看板读数。
     *
     * @param days 统计天数（1–365，越界收敛）
     */
    public AiCostSummaryVO summary(int days) {
        int rangeDays = Math.min(365, Math.max(1, days));
        LocalDateTime to = LocalDateTime.now();
        LocalDateTime from = to.minusDays(rangeDays);
        Long collegeId = adminScopeGuard.currentCollegeFilter();
        Map<String, AiModelPrice> prices = priceService.priceIndex();

        List<AiModelCostRow> modelRows = collegeId == null
                ? callLogMapper.selectCostByModel(from, to)
                : callLogMapper.selectCostByModelForCollege(from, to, collegeId);
        List<AiModelDayRow> dayRows = collegeId == null
                ? callLogMapper.selectCostByDayModel(from, to)
                : callLogMapper.selectCostByDayModelForCollege(from, to, collegeId);

        List<AiModelCostVO> models = new ArrayList<>(modelRows.size());
        Set<String> unpriced = new LinkedHashSet<>();
        long totalCalls = 0;
        long totalPrompt = 0;
        long totalCompletion = 0;
        long pricedCalls = 0;
        BigDecimal totalCost = BigDecimal.ZERO;

        for (AiModelCostRow row : modelRows) {
            long calls = value(row.getCalls());
            long prompt = value(row.getPromptTokens());
            long completion = value(row.getCompletionTokens());
            totalCalls += calls;
            totalPrompt += prompt;
            totalCompletion += completion;

            AiModelPrice price = prices.get(row.getModel());
            BigDecimal cost = estimate(price, prompt, completion);
            String label = modelLabel(row.getProvider(), row.getModel());
            if (cost == null) {
                unpriced.add(label);
            } else {
                pricedCalls += calls;
                totalCost = totalCost.add(cost);
            }
            models.add(new AiModelCostVO(
                    row.getProvider(), row.getModel(), calls, prompt, completion,
                    price == null ? null : price.getInputPer1k(),
                    price == null ? null : price.getOutputPer1k(),
                    price == null ? null : price.getCurrency(),
                    cost, cost != null));
        }

        BigDecimal estimatedCost = pricedCalls == 0 && totalCalls > 0 ? null : scale(totalCost);

        return new AiCostSummaryVO(
                rangeDays,
                COLLECTION_NOTE,
                totalCalls,
                totalPrompt,
                totalCompletion,
                estimatedCost,
                pricedCalls,
                new ArrayList<>(unpriced),
                models,
                daily(dayRows, prices),
                capacity(collegeId));
    }

    private List<AiDailyCostVO> daily(List<AiModelDayRow> rows, Map<String, AiModelPrice> prices) {
        Map<String, long[]> tokens = new LinkedHashMap<>();
        Map<String, BigDecimal> cost = new LinkedHashMap<>();
        Map<String, Boolean> priced = new LinkedHashMap<>();
        for (AiModelDayRow row : rows) {
            String day = row.getDay();
            long[] bucket = tokens.computeIfAbsent(day, key -> new long[2]);
            bucket[0] += value(row.getCalls());
            long prompt = value(row.getPromptTokens());
            long completion = value(row.getCompletionTokens());
            bucket[1] += prompt + completion;
            BigDecimal rowCost = estimate(prices.get(row.getModel()), prompt, completion);
            if (rowCost != null) {
                cost.merge(day, rowCost, BigDecimal::add);
                priced.put(day, true);
            }
        }
        List<AiDailyCostVO> result = new ArrayList<>(tokens.size());
        tokens.forEach((day, bucket) -> result.add(new AiDailyCostVO(
                day, bucket[0], bucket[1],
                priced.getOrDefault(day, false) ? scale(cost.get(day)) : null)));
        return result;
    }

    private AiCostCapacityVO capacity(Long collegeId) {
        LocalDateTime from = LocalDate.now().atStartOfDay();
        LocalDateTime to = LocalDateTime.now().plusSeconds(1);
        AiCapacityRow row = collegeId == null
                ? callLogMapper.selectCapacity(from, to)
                : callLogMapper.selectCapacityForCollege(from, to, collegeId);
        long peak = collegeId == null
                ? zeroIfNull(callLogMapper.selectPeakCallsPerMinute(from, to))
                : zeroIfNull(callLogMapper.selectPeakCallsPerMinuteForCollege(from, to, collegeId));

        long calls = row == null ? 0 : value(row.getCalls());
        long success = row == null ? 0 : value(row.getSuccessCalls());
        BigDecimal successRate = calls == 0 ? null
                : BigDecimal.valueOf(success).divide(BigDecimal.valueOf(calls), 4, RoundingMode.HALF_UP);

        Map<String, Object> quota = quotaService.describe();
        return new AiCostCapacityVO(
                Boolean.TRUE.equals(quota.get("enabled")),
                quota.get("dailyRequestLimit") instanceof Number n ? n.intValue() : 0,
                quota.get("dailyTokenBudget") instanceof Number n ? n.longValue() : 0,
                String.valueOf(quota.get("backend")),
                calls,
                row == null ? 0 : value(row.getTokens()),
                row == null ? 0 : value(row.getActiveUsers()),
                peak,
                row == null ? 0 : value(row.getAvgDurationMs()),
                row == null ? 0 : value(row.getMaxDurationMs()),
                success,
                successRate);
    }

    private BigDecimal estimate(AiModelPrice price, long promptTokens, long completionTokens) {
        if (price == null) {
            return null;
        }
        BigDecimal input = price.getInputPer1k() == null ? BigDecimal.ZERO : price.getInputPer1k();
        BigDecimal output = price.getOutputPer1k() == null ? BigDecimal.ZERO : price.getOutputPer1k();
        BigDecimal promptCost = input.multiply(BigDecimal.valueOf(promptTokens))
                .divide(THOUSAND, 6, RoundingMode.HALF_UP);
        BigDecimal completionCost = output.multiply(BigDecimal.valueOf(completionTokens))
                .divide(THOUSAND, 6, RoundingMode.HALF_UP);
        return promptCost.add(completionCost);
    }

    private BigDecimal scale(BigDecimal value) {
        return (value == null ? BigDecimal.ZERO : value).setScale(4, RoundingMode.HALF_UP);
    }

    private String modelLabel(String provider, String model) {
        if (model == null || model.isBlank()) {
            return "未标注模型";
        }
        return provider == null || provider.isBlank() ? model : provider + " / " + model;
    }

    private static long value(Long number) {
        return number == null ? 0 : number;
    }

    private static long zeroIfNull(Long number) {
        return number == null ? 0 : number;
    }
}