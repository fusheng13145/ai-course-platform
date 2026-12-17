package com.aicourse.openapi.domain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@Component
public class HttpOpenApiWebhookSender implements OpenApiWebhookSender {

    private static final Logger log = LoggerFactory.getLogger(HttpOpenApiWebhookSender.class);
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Override
    public SendResult send(String url, String body, String signature, String eventType) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/json")
                    .header("X-OpenApi-Event", eventType)
                    .header("X-OpenApi-Signature", signature)
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            boolean ok = status >= 200 && status < 300;
            return new SendResult(ok, status, ok ? null : "HTTP " + status);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("[openapi-webhook] 发送被中断 url={}", url);
            return new SendResult(false, 0, "interrupted");
        } catch (Exception e) {
            log.warn("[openapi-webhook] 发送失败 url={}: {}", url, e.toString());
            return new SendResult(false, 0, e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
