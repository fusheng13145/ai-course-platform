package com.aicourse.openapi.domain;

import com.aicourse.openapi.model.IssuedWebhook;
import com.aicourse.openapi.model.OpenApiWebhook;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;

/** Webhook 订阅、事件入队与重试投递（D-06）。 */
public interface OpenApiWebhookService extends IService<OpenApiWebhook> {

    IssuedWebhook createWebhook(String name, String url, String eventTypes, Long createdBy);

    List<OpenApiWebhook> listWebhooks();

    void deactivate(Long id);

    /** 为订阅入队一条 test.ping 事件。 */
    void enqueueTest(Long webhookId);

    /** 事件总线发布：为匹配的启用订阅各写一条待投递记录，失败不影响主业务。 */
    int publishEvent(String eventType, String payloadJson);

    /** 领取到期的 PENDING 投递并发送，最多重试 3 次，超过置 DEAD。 */
    int dispatchPending();

    /** HMAC-SHA256 十六进制签名（与 X-OpenApi-Signature 同口径，便于测试/文档）。 */
    static String sign(String secret, String body) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(
                    secret.getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] out = mac.doFinal(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return "sha256=" + sb;
        } catch (Exception e) {
            throw new IllegalStateException("无法计算 Webhook 签名", e);
        }
    }
}
