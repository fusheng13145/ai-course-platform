package com.aicourse.openapi.domain;

import com.aicourse.ai.domain.AiAssistantSecretCodec;
import com.aicourse.openapi.infrastructure.OpenApiWebhookDeliveryMapper;
import com.aicourse.openapi.infrastructure.OpenApiWebhookMapper;
import com.aicourse.openapi.model.IssuedWebhook;
import com.aicourse.openapi.model.OpenApiWebhook;
import com.aicourse.openapi.model.OpenApiWebhookDelivery;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.NullNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

@Service
public class OpenApiWebhookServiceImpl
        extends ServiceImpl<OpenApiWebhookMapper, OpenApiWebhook>
        implements OpenApiWebhookService {

    private static final Logger log = LoggerFactory.getLogger(OpenApiWebhookServiceImpl.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final long DEFAULT_TENANT_ID = 1L;
    private static final int MAX_ATTEMPTS = 3;
    private static final int BATCH_SIZE = 20;

    private final OpenApiWebhookDeliveryMapper deliveryMapper;
    private final AiAssistantSecretCodec secretCodec;
    private final OpenApiWebhookSender sender;
    private final ObjectMapper objectMapper;

    public OpenApiWebhookServiceImpl(OpenApiWebhookDeliveryMapper deliveryMapper,
                                     AiAssistantSecretCodec secretCodec,
                                     OpenApiWebhookSender sender,
                                     ObjectMapper objectMapper) {
        this.deliveryMapper = deliveryMapper;
        this.secretCodec = secretCodec;
        this.sender = sender;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public IssuedWebhook createWebhook(String name, String url, String eventTypes, Long createdBy) {
        if (name == null || name.isBlank()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "订阅名称不能为空");
        }
        String normalizedUrl = url == null ? "" : url.trim();
        try {
            URI uri = URI.create(normalizedUrl);
            String scheme = uri.getScheme();
            if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) || uri.getHost() == null) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "回调地址必须是 http/https URL");
            }
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "回调地址格式不正确");
        }
        byte[] raw = new byte[24];
        RANDOM.nextBytes(raw);
        String secret = "whsec_" + Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        OpenApiWebhook webhook = new OpenApiWebhook();
        webhook.setTenantId(DEFAULT_TENANT_ID);
        webhook.setName(name.trim());
        webhook.setUrl(normalizedUrl);
        webhook.setEventTypes(eventTypes == null || eventTypes.isBlank() ? "*" : eventTypes.trim());
        webhook.setSecretCipher(secretCodec.encrypt(secret));
        webhook.setIsActive(true);
        webhook.setCreatedBy(createdBy);
        webhook.setCreatedAt(LocalDateTime.now());
        webhook.setUpdatedAt(LocalDateTime.now());
        this.save(webhook);
        return new IssuedWebhook(webhook.getId(), webhook.getName(), webhook.getUrl(),
                webhook.getEventTypes(), secret, webhook.getCreatedAt());
    }

    @Override
    public List<OpenApiWebhook> listWebhooks() {
        return this.list(new LambdaQueryWrapper<OpenApiWebhook>().orderByDesc(OpenApiWebhook::getCreatedAt));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deactivate(Long id) {
        OpenApiWebhook webhook = this.getById(id);
        if (webhook == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "Webhook 不存在");
        }
        webhook.setIsActive(false);
        webhook.setUpdatedAt(LocalDateTime.now());
        this.updateById(webhook);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void enqueueTest(Long webhookId) {
        OpenApiWebhook webhook = this.getById(webhookId);
        if (webhook == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "Webhook 不存在");
        }
        if (!Boolean.TRUE.equals(webhook.getIsActive())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "Webhook 已停用");
        }
        insertDelivery(webhook, "test.ping", "{\"message\":\"webhook test\"}");
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public int publishEvent(String eventType, String payloadJson) {
        if (eventType == null || eventType.isBlank()) {
            return 0;
        }
        String type = eventType.trim();
        List<OpenApiWebhook> hooks = this.list(new LambdaQueryWrapper<OpenApiWebhook>()
                .eq(OpenApiWebhook::getIsActive, true));
        int queued = 0;
        for (OpenApiWebhook hook : hooks) {
            if (matches(hook.getEventTypes(), type)) {
                insertDelivery(hook, type, payloadJson);
                queued++;
            }
        }
        return queued;
    }

    @Override
    public int dispatchPending() {
        LocalDateTime now = LocalDateTime.now();
        List<OpenApiWebhookDelivery> pending = deliveryMapper.selectList(
                new LambdaQueryWrapper<OpenApiWebhookDelivery>()
                        .eq(OpenApiWebhookDelivery::getStatus, "PENDING")
                        .and(w -> w.isNull(OpenApiWebhookDelivery::getNextRetryAt)
                                .or().le(OpenApiWebhookDelivery::getNextRetryAt, now))
                        .orderByAsc(OpenApiWebhookDelivery::getId)
                        .last("LIMIT " + BATCH_SIZE));
        int sent = 0;
        for (OpenApiWebhookDelivery delivery : pending) {
            if (deliver(delivery)) {
                sent++;
            }
        }
        return sent;
    }

    private boolean deliver(OpenApiWebhookDelivery delivery) {
        OpenApiWebhook hook = this.getById(delivery.getWebhookId());
        int attempts = delivery.getAttempts() == null ? 0 : delivery.getAttempts();
        if (hook == null || !Boolean.TRUE.equals(hook.getIsActive())) {
            delivery.setStatus("DEAD");
            delivery.setLastError("订阅不存在或已停用");
            delivery.setUpdatedAt(LocalDateTime.now());
            deliveryMapper.updateById(delivery);
            return false;
        }
        String secret;
        try {
            secret = secretCodec.decrypt(hook.getSecretCipher());
        } catch (Exception e) {
            log.warn("[openapi-webhook] 签名密钥解密失败 webhookId={}: {}", hook.getId(), e.toString());
            secret = null;
        }
        if (secret == null) {
            delivery.setStatus("DEAD");
            delivery.setLastError("签名密钥不可用");
            delivery.setUpdatedAt(LocalDateTime.now());
            deliveryMapper.updateById(delivery);
            return false;
        }
        String signature = OpenApiWebhookService.sign(secret, delivery.getPayload());
        OpenApiWebhookSender.SendResult result = sender.send(
                hook.getUrl(), delivery.getPayload(), signature, delivery.getEventType());
        attempts++;
        delivery.setAttempts(attempts);
        delivery.setLastStatusCode(result.statusCode());
        delivery.setUpdatedAt(LocalDateTime.now());
        if (result.success()) {
            delivery.setStatus("SUCCESS");
            delivery.setLastError(null);
            delivery.setNextRetryAt(null);
            deliveryMapper.updateById(delivery);
            return true;
        }
        delivery.setLastError(truncate(result.error()));
        if (attempts >= MAX_ATTEMPTS) {
            delivery.setStatus("DEAD");
            delivery.setNextRetryAt(null);
        } else {
            delivery.setStatus("PENDING");
            delivery.setNextRetryAt(LocalDateTime.now().plusSeconds(60L * (1L << (attempts - 1))));
        }
        deliveryMapper.updateById(delivery);
        log.warn("[openapi-webhook] 投递失败 id={} attempts={} status={}", delivery.getId(), attempts, delivery.getStatus());
        return false;
    }

    private void insertDelivery(OpenApiWebhook hook, String eventType, String payloadJson) {
        OpenApiWebhookDelivery delivery = new OpenApiWebhookDelivery();
        delivery.setTenantId(hook.getTenantId() == null ? Long.valueOf(DEFAULT_TENANT_ID) : hook.getTenantId());
        delivery.setWebhookId(hook.getId());
        delivery.setEventType(eventType);
        delivery.setPayload(envelope(eventType, payloadJson));
        delivery.setStatus("PENDING");
        delivery.setAttempts(0);
        delivery.setNextRetryAt(LocalDateTime.now());
        delivery.setCreatedAt(LocalDateTime.now());
        delivery.setUpdatedAt(LocalDateTime.now());
        deliveryMapper.insert(delivery);
    }

    private String envelope(String eventType, String payloadJson) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("eventType", eventType);
        node.put("timestamp", LocalDateTime.now().toString());
        try {
            JsonNode data = payloadJson == null || payloadJson.isBlank()
                    ? NullNode.getInstance() : objectMapper.readTree(payloadJson);
            node.set("data", data);
        } catch (Exception e) {
            log.warn("[openapi-webhook] 事件载荷不是合法 JSON，按文本包装 type={}", eventType);
            node.put("data", String.valueOf(payloadJson));
        }
        return node.toString();
    }

    private static boolean matches(String configured, String eventType) {
        if (configured == null || configured.isBlank() || "*".equals(configured.trim())) {
            return true;
        }
        return Arrays.stream(configured.split(","))
                .map(String::trim)
                .anyMatch(item -> "*".equals(item) || item.equals(eventType));
    }

    private static String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() > 500 ? value.substring(0, 500) : value;
    }
}
