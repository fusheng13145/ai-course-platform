package com.aicourse.openapi.domain;

import com.aicourse.openapi.model.IssuedApiKey;
import com.aicourse.openapi.model.OpenApiKey;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

/** 开放 API 密钥（D-06）：数据库只保存 SHA-256 摘要，明文仅在签发时返回一次。 */
public interface OpenApiKeyService extends IService<OpenApiKey> {

    IssuedApiKey issue(String name, Long ownerUserId, Integer expiresInDays);

    List<OpenApiKey> listKeys();

    void revoke(Long id);

    /** 校验原始密钥，有效则返回对应记录并更新 last_used_at；无效返回 null。 */
    OpenApiKey authenticate(String rawKey);
}
