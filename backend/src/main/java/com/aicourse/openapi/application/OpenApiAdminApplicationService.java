package com.aicourse.openapi.application;

import com.aicourse.openapi.domain.OpenApiKeyService;
import com.aicourse.openapi.domain.OpenApiWebhookService;
import com.aicourse.openapi.model.IssuedApiKey;
import com.aicourse.openapi.model.IssuedWebhook;
import com.aicourse.openapi.model.OpenApiKey;
import com.aicourse.openapi.model.OpenApiKeyCreatedVO;
import com.aicourse.openapi.model.OpenApiKeyVO;
import com.aicourse.openapi.model.OpenApiWebhook;
import com.aicourse.openapi.model.OpenApiWebhookCreatedVO;
import com.aicourse.openapi.model.OpenApiWebhookVO;
import org.springframework.stereotype.Service;

import java.util.List;

/** 管理端开放 API 用例（D-06）：API Key 与 Webhook 订阅管理。 */
@Service
public class OpenApiAdminApplicationService {

    private final OpenApiKeyService keyService;
    private final OpenApiWebhookService webhookService;

    public OpenApiAdminApplicationService(OpenApiKeyService keyService,
                                          OpenApiWebhookService webhookService) {
        this.keyService = keyService;
        this.webhookService = webhookService;
    }

    public OpenApiKeyCreatedVO createKey(String name, Integer expiresInDays, Long operatorId) {
        IssuedApiKey issued = keyService.issue(name, operatorId, expiresInDays);
        OpenApiKeyCreatedVO vo = new OpenApiKeyCreatedVO();
        vo.setId(issued.id());
        vo.setName(issued.name());
        vo.setKeyPrefix(issued.keyPrefix());
        vo.setApiKey(issued.apiKey());
        vo.setExpiresAt(issued.expiresAt());
        return vo;
    }

    public List<OpenApiKeyVO> listKeys() {
        return keyService.listKeys().stream().map(OpenApiAdminApplicationService::toVO).toList();
    }

    public void revokeKey(Long id) {
        keyService.revoke(id);
    }

    public OpenApiWebhookCreatedVO createWebhook(String name, String url, String eventTypes, Long operatorId) {
        IssuedWebhook issued = webhookService.createWebhook(name, url, eventTypes, operatorId);
        OpenApiWebhookCreatedVO vo = new OpenApiWebhookCreatedVO();
        vo.setId(issued.id());
        vo.setName(issued.name());
        vo.setUrl(issued.url());
        vo.setEventTypes(issued.eventTypes());
        vo.setSecret(issued.secret());
        vo.setCreatedAt(issued.createdAt());
        return vo;
    }

    public List<OpenApiWebhookVO> listWebhooks() {
        return webhookService.listWebhooks().stream().map(OpenApiAdminApplicationService::toVO).toList();
    }

    public void deactivateWebhook(Long id) {
        webhookService.deactivate(id);
    }

    public void testWebhook(Long id) {
        webhookService.enqueueTest(id);
    }

    private static OpenApiKeyVO toVO(OpenApiKey key) {
        OpenApiKeyVO vo = new OpenApiKeyVO();
        vo.setId(key.getId());
        vo.setName(key.getName());
        vo.setKeyPrefix(key.getKeyPrefix());
        vo.setScopes(key.getScopes());
        vo.setIsActive(key.getIsActive());
        vo.setExpiresAt(key.getExpiresAt());
        vo.setLastUsedAt(key.getLastUsedAt());
        vo.setCreatedAt(key.getCreatedAt());
        return vo;
    }

    private static OpenApiWebhookVO toVO(OpenApiWebhook webhook) {
        OpenApiWebhookVO vo = new OpenApiWebhookVO();
        vo.setId(webhook.getId());
        vo.setName(webhook.getName());
        vo.setUrl(webhook.getUrl());
        vo.setEventTypes(webhook.getEventTypes());
        vo.setIsActive(webhook.getIsActive());
        vo.setCreatedAt(webhook.getCreatedAt());
        return vo;
    }
}
