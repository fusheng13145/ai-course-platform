package com.aicourse.ai.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * AI 模型单价（SC-07 成本看板）。
 *
 * <p>价格由管理员在后台维护，不写死在代码或配置文件里：供应商调价时只需改一行，
 * 成本看板按「实际 token × 当前单价」现算。历史成本不做追溯改写——这是估算口径，
 * 不是财务结算口径。</p>
 */
@TableName("ai_model_prices")
@Data
public class AiModelPrice {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 模型名，与 {@code ai_call_logs.model} 对齐（唯一）。 */
    private String model;

    /** 供应商；仅用于展示，价格按模型唯一。 */
    private String provider;

    /** 输入单价：元 / 千 token。 */
    @TableField("input_per_1k")
    private BigDecimal inputPer1k;

    /** 输出单价：元 / 千 token。 */
    @TableField("output_per_1k")
    private BigDecimal outputPer1k;

    /** 币种（当前仅 CNY）。 */
    private String currency;

    /** 最后修改人。 */
    @TableField("updated_by")
    private Long updatedBy;

    @TableField("updated_at")
    private LocalDateTime updatedAt;
}