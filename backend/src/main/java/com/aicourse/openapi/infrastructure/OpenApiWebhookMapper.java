package com.aicourse.openapi.infrastructure;

import com.aicourse.openapi.model.OpenApiWebhook;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface OpenApiWebhookMapper extends BaseMapper<OpenApiWebhook> {
}
