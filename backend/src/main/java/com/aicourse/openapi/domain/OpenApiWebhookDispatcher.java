package com.aicourse.openapi.domain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 定时领取 PENDING Webhook 投递（D-06），失败按服务内退避重试，最多 3 次。 */
@Component
public class OpenApiWebhookDispatcher {

    private static final Logger log = LoggerFactory.getLogger(OpenApiWebhookDispatcher.class);
    private final OpenApiWebhookService webhookService;

    public OpenApiWebhookDispatcher(OpenApiWebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @Scheduled(fixedDelayString = "${openapi.webhook.poll-ms:60000}",
            initialDelayString = "${openapi.webhook.initial-delay-ms:30000}")
    public void dispatch() {
        try {
            int sent = webhookService.dispatchPending();
            if (sent > 0) {
                log.info("[openapi-webhook] 本轮投递成功 {} 条", sent);
            }
        } catch (Exception e) {
            log.warn("[openapi-webhook] 调度执行失败：{}", e.toString());
        }
    }
}
