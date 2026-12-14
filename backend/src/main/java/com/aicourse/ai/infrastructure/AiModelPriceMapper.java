package com.aicourse.ai.infrastructure;

import com.aicourse.ai.model.AiModelPrice;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * AI 模型单价 Mapper。
 */
@Mapper
public interface AiModelPriceMapper extends BaseMapper<AiModelPrice> {
}