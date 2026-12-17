package com.aicourse.openapi.model;

/** 新签发 API Key 的明文只返回一次，不落库。 */
public record IssuedApiKey(Long id, String name, String keyPrefix, String apiKey, java.time.LocalDateTime expiresAt) {
}
