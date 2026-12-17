package com.aicourse.openapi.domain;

/** Webhook HTTP 发送抽象，便于单体测试替换真实网络。 */
public interface OpenApiWebhookSender {

    SendResult send(String url, String body, String signature, String eventType);

    record SendResult(boolean success, int statusCode, String error) {
    }
}
