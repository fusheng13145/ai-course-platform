-- SC-07（2026-12-14）：AI 成本看板的单价配置。
-- 为什么不把单价写进代码/配置文件：模型价格会随供应商调整，写死就会出现「页面显示的成本是错的」；
-- 由管理员在后台维护单价，成本一律按「实际 token × 当前单价」现算，历史成本不做追溯改写。
-- 单位：元 / 千 token（输入、输出分开计价）；currency 目前只支持 CNY。
CREATE TABLE ai_model_prices (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    model         VARCHAR(128)  NOT NULL COMMENT '模型名（与 ai_call_logs.model 对齐，唯一）',
    provider      VARCHAR(64)   NULL     COMMENT '供应商；仅用于展示，价格按模型唯一',
    input_per_1k  DECIMAL(12,6) NOT NULL DEFAULT 0 COMMENT '输入单价：元/千 token',
    output_per_1k DECIMAL(12,6) NOT NULL DEFAULT 0 COMMENT '输出单价：元/千 token',
    currency      VARCHAR(8)    NOT NULL DEFAULT 'CNY' COMMENT '币种（当前仅 CNY）',
    updated_by    BIGINT        NULL     COMMENT '最后修改人',
    updated_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_ai_model_prices_model (model)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'AI 模型单价（成本看板按实际 token 现算）';