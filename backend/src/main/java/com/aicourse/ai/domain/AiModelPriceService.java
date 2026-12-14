package com.aicourse.ai.domain;

import com.aicourse.ai.model.AiModelPrice;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * AI 模型单价维护（SC-07 成本看板的数据源之一）。
 *
 * <p>单价是管理员维护的运营参数，不是代码常量：供应商调价时改一行即可，
 * 不重新发版。成本看板只按「实际 token × 当前单价」现算，不做历史追溯改写。</p>
 */
public interface AiModelPriceService {

    /** 全部单价，按模型名升序。 */
    List<AiModelPrice> listAll();

    /** 单价索引：model → 单价（成本计算热路径）。 */
    Map<String, AiModelPrice> priceIndex();

    /**
     * 新增或更新某模型的单价（按 model 唯一）。
     *
     * @param model       模型名（与 ai_call_logs.model 对齐）
     * @param provider    供应商，可空
     * @param inputPer1k  输入单价（元/千 token），不得为负
     * @param outputPer1k 输出单价（元/千 token），不得为负
     * @param currency    币种，当前仅 CNY
     * @param adminId     操作管理员
     * @return 保存后的行
     */
    AiModelPrice upsert(String model, String provider,
                        BigDecimal inputPer1k, BigDecimal outputPer1k,
                        String currency, Long adminId);

    /**
     * 删除某模型单价。
     *
     * @return true=确实删了一行
     */
    boolean removeByModel(String model);
}