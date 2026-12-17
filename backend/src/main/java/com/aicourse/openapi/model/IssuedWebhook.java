package com.aicourse.openapi.model;

/** 新建 Webhook 的签名密钥明文只返回一次，库里只存密文。 */
public record IssuedWebhook(Long id, String name, String url, String eventTypes, String secret, java.time.LocalDateTime createdAt) {
}
