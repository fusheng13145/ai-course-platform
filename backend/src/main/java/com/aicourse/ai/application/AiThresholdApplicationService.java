package com.aicourse.ai.application;

import com.aicourse.ai.api.dto.AiSceneThresholdDTO;
import com.aicourse.ai.domain.AiModelPriceService;
import com.aicourse.ai.infrastructure.AiCallLogMapper;
import com.aicourse.ai.infrastructure.AiSceneThresholdMapper;
import com.aicourse.ai.model.AiModelPrice;
import com.aicourse.ai.model.AiSceneMetricRow;
import com.aicourse.ai.model.AiSceneModelRow;
import com.aicourse.ai.model.AiSceneThreshold;
import com.aicourse.ai.model.AiThresholdEvaluationVO;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AI 场景质量/成本阈值评估与维护（X-06-5）。
 *
 * <p>阈值配置存 {@code ai_scene_thresholds}；评估直接读 {@code ai_call_logs} 真实调用事实，
 * 不伪造读数。模型未配置单价时成本阈值标记“未评估”（{@code costNote}），不以 0 冒充免费。</p>
 */
@Service
public class AiThresholdApplicationService {

    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000);

    private final AiSceneThresholdMapper thresholdMapper;
    private final AiCallLogMapper callLogMapper;
    private final AiModelPriceService priceService;

    public AiThresholdApplicationService(AiSceneThresholdMapper thresholdMapper,
                                         AiCallLogMapper callLogMapper,
                                         AiModelPriceService priceService) {
        this.thresholdMapper = thresholdMapper;
        this.callLogMapper = callLogMapper;
        this.priceService = priceService;
    }

    /** 按时间窗评估所有已配置场景阈值。 */
    public List<AiThresholdEvaluationVO> evaluate(int days) {
        int rangeDays = Math.min(365, Math.max(1, days));
        LocalDateTime to = LocalDateTime.now();
        LocalDateTime from = to.minusDays(rangeDays);

        Map<String, AiSceneMetricRow> metrics = new HashMap<>();
        for (AiSceneMetricRow row : callLogMapper.selectSceneMetrics(from, to)) {
            metrics.put(row.getScene(), row);
        }
        Map<String, List<AiSceneModelRow>> usageByScene = new HashMap<>();
        for (AiSceneModelRow row : callLogMapper.selectSceneModelUsage(from, to)) {
            usageByScene.computeIfAbsent(row.getScene(), k -> new ArrayList<>()).add(row);
        }
        Map<String, AiModelPrice> prices = priceService.priceIndex();

        List<AiSceneThreshold> thresholds = thresholdMapper.selectList(
                new LambdaQueryWrapper<AiSceneThreshold>().orderByAsc(AiSceneThreshold::getScene));
        List<AiThresholdEvaluationVO> result = new ArrayList<>(thresholds.size());
        for (AiSceneThreshold threshold : thresholds) {
            result.add(evaluateOne(threshold, metrics.get(threshold.getScene()),
                    usageByScene.getOrDefault(threshold.getScene(), List.of()), prices, rangeDays));
        }
        return result;
    }

    private AiThresholdEvaluationVO evaluateOne(AiSceneThreshold threshold, AiSceneMetricRow metric,
                                                List<AiSceneModelRow> usage,
                                                Map<String, AiModelPrice> prices, int rangeDays) {
        AiThresholdEvaluationVO vo = new AiThresholdEvaluationVO();
        vo.setScene(threshold.getScene());
        vo.setEnabled(threshold.getEnabled() == null || threshold.getEnabled() == 1);
        vo.setMinSuccessRate(threshold.getMinSuccessRate());
        vo.setMaxAvgDurationMs(threshold.getMaxAvgDurationMs());
        vo.setMaxFallbackRate(threshold.getMaxFallbackRate());
        vo.setMaxDailyCost(threshold.getMaxDailyCost());

        long calls = metric == null || metric.getCalls() == null ? 0 : metric.getCalls();
        vo.setCalls(calls);
        if (calls == 0) {
            vo.setStatus("NO_DATA");
            vo.setBreach(false);
            return vo;
        }
        long success = metric.getSuccessCalls() == null ? 0 : metric.getSuccessCalls();
        long fallback = metric.getFallbackCalls() == null ? 0 : metric.getFallbackCalls();
        BigDecimal successRate = BigDecimal.valueOf(success)
                .divide(BigDecimal.valueOf(calls), 4, RoundingMode.HALF_UP);
        BigDecimal fallbackRate = BigDecimal.valueOf(fallback)
                .divide(BigDecimal.valueOf(calls), 4, RoundingMode.HALF_UP);
        BigDecimal avgDuration = BigDecimal.valueOf(metric.getAvgDurationMs() == null ? 0 : metric.getAvgDurationMs());
        vo.setSuccessRate(successRate);
        vo.setFallbackRate(fallbackRate);
        vo.setAvgDurationMs(avgDuration);

        if (!vo.isEnabled()) {
            vo.setStatus("DISABLED");
            vo.setBreach(false);
            return vo;
        }

        if (threshold.getMinSuccessRate() != null && successRate.compareTo(threshold.getMinSuccessRate()) < 0) {
            vo.getBreaches().add("成功率 " + successRate + " 低于下限 " + threshold.getMinSuccessRate());
        }
        if (threshold.getMaxAvgDurationMs() != null && avgDuration.compareTo(
                BigDecimal.valueOf(threshold.getMaxAvgDurationMs())) > 0) {
            vo.getBreaches().add("平均耗时 " + avgDuration + "ms 超过上限 " + threshold.getMaxAvgDurationMs() + "ms");
        }
        if (threshold.getMaxFallbackRate() != null && fallbackRate.compareTo(threshold.getMaxFallbackRate()) > 0) {
            vo.getBreaches().add("回落率 " + fallbackRate + " 超过上限 " + threshold.getMaxFallbackRate());
        }
        if (threshold.getMaxDailyCost() != null) {
            BigDecimal totalCost = BigDecimal.ZERO;
            boolean unpriced = false;
            for (AiSceneModelRow row : usage) {
                AiModelPrice price = prices.get(row.getModel());
                if (price == null) {
                    unpriced = true;
                    continue;
                }
                BigDecimal input = price.getInputPer1k() == null ? BigDecimal.ZERO : price.getInputPer1k();
                BigDecimal output = price.getOutputPer1k() == null ? BigDecimal.ZERO : price.getOutputPer1k();
                totalCost = totalCost.add(input.multiply(BigDecimal.valueOf(
                                row.getPromptTokens() == null ? 0 : row.getPromptTokens()))
                        .divide(THOUSAND, 6, RoundingMode.HALF_UP))
                        .add(output.multiply(BigDecimal.valueOf(
                                row.getCompletionTokens() == null ? 0 : row.getCompletionTokens()))
                        .divide(THOUSAND, 6, RoundingMode.HALF_UP));
            }
            if (unpriced) {
                vo.setCostNote("存在未配置单价的模型，成本阈值未评估");
            } else {
                BigDecimal dailyCost = totalCost.divide(BigDecimal.valueOf(rangeDays), 4, RoundingMode.HALF_UP);
                vo.setDailyCost(dailyCost);
                if (dailyCost.compareTo(threshold.getMaxDailyCost()) > 0) {
                    vo.getBreaches().add("日均成本 " + dailyCost + " 超过上限 " + threshold.getMaxDailyCost());
                }
            }
        }
        vo.setBreach(!vo.getBreaches().isEmpty());
        vo.setStatus(vo.isBreach() ? "BREACH" : "OK");
        return vo;
    }

    /** 新增或更新某个场景的阈值配置（scene 唯一）。 */
    public AiSceneThreshold upsert(AiSceneThresholdDTO dto, Long adminId) {
        if (dto == null || dto.getScene() == null || dto.getScene().isBlank()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "scene 不能为空");
        }
        if (dto.getMinSuccessRate() == null && dto.getMaxAvgDurationMs() == null
                && dto.getMaxFallbackRate() == null && dto.getMaxDailyCost() == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "至少配置一项阈值");
        }
        String scene = dto.getScene().trim().toUpperCase(Locale.ROOT);
        AiSceneThreshold existing = thresholdMapper.selectOne(
                new LambdaQueryWrapper<AiSceneThreshold>().eq(AiSceneThreshold::getScene, scene));
        AiSceneThreshold entity = existing != null ? existing : new AiSceneThreshold();
        entity.setScene(scene);
        entity.setMinSuccessRate(dto.getMinSuccessRate());
        entity.setMaxAvgDurationMs(dto.getMaxAvgDurationMs());
        entity.setMaxFallbackRate(dto.getMaxFallbackRate());
        entity.setMaxDailyCost(dto.getMaxDailyCost());
        entity.setEnabled(Boolean.FALSE.equals(dto.getEnabled()) ? 0 : 1);
        entity.setUpdatedBy(adminId);
        if (existing == null) {
            thresholdMapper.insert(entity);
        } else {
            thresholdMapper.updateById(entity);
        }
        return entity;
    }
}