package com.aicourse.ai.domain;

import com.aicourse.ai.infrastructure.AiModelPriceMapper;
import com.aicourse.ai.model.AiModelPrice;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@link AiModelPriceService} 实现：按 model 唯一键 upsert。
 */
@Service
public class AiModelPriceServiceImpl implements AiModelPriceService {

    private final AiModelPriceMapper mapper;

    public AiModelPriceServiceImpl(AiModelPriceMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<AiModelPrice> listAll() {
        return mapper.selectList(new LambdaQueryWrapper<AiModelPrice>()
                .orderByAsc(AiModelPrice::getModel));
    }

    @Override
    public Map<String, AiModelPrice> priceIndex() {
        Map<String, AiModelPrice> index = new LinkedHashMap<>();
        for (AiModelPrice price : listAll()) {
            index.put(price.getModel(), price);
        }
        return index;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AiModelPrice upsert(String model, String provider,
                               BigDecimal inputPer1k, BigDecimal outputPer1k,
                               String currency, Long adminId) {
        String normalized = normalizeModel(model);
        BigDecimal input = nonNegative(inputPer1k, "输入单价");
        BigDecimal output = nonNegative(outputPer1k, "输出单价");
        String cur = normalizeCurrency(currency);

        AiModelPrice existing = mapper.selectOne(new LambdaQueryWrapper<AiModelPrice>()
                .eq(AiModelPrice::getModel, normalized));
        AiModelPrice row = existing == null ? new AiModelPrice() : existing;
        row.setModel(normalized);
        row.setProvider(provider == null || provider.isBlank() ? null : provider.trim());
        row.setInputPer1k(input);
        row.setOutputPer1k(output);
        row.setCurrency(cur);
        row.setUpdatedBy(adminId);
        row.setUpdatedAt(LocalDateTime.now());
        if (existing == null) {
            mapper.insert(row);
        } else {
            mapper.updateById(row);
        }
        return row;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean removeByModel(String model) {
        String normalized = normalizeModel(model);
        return mapper.delete(new LambdaQueryWrapper<AiModelPrice>()
                .eq(AiModelPrice::getModel, normalized)) > 0;
    }

    private String normalizeModel(String model) {
        String trimmed = model == null ? "" : model.trim();
        if (trimmed.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "模型名不能为空");
        }
        if (trimmed.length() > 128) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "模型名过长（最多 128 字符）");
        }
        return trimmed;
    }

    private BigDecimal nonNegative(BigDecimal value, String label) {
        if (value == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, label + "不能为空");
        }
        if (value.signum() < 0) {
            throw new BusinessException(ApiCode.BAD_REQUEST, label + "不能为负数");
        }
        return value;
    }

    private String normalizeCurrency(String currency) {
        String cur = currency == null ? "CNY" : currency.trim().toUpperCase();
        if (!"CNY".equals(cur)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "当前只支持 CNY 计价");
        }
        return cur;
    }
}