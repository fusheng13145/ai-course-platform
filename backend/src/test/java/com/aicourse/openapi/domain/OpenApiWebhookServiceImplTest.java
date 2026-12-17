package com.aicourse.openapi.domain;

import com.aicourse.ai.domain.AiAssistantSecretCodec;
import com.aicourse.openapi.infrastructure.OpenApiWebhookDeliveryMapper;
import com.aicourse.openapi.infrastructure.OpenApiWebhookMapper;
import com.aicourse.openapi.model.IssuedWebhook;
import com.aicourse.openapi.model.OpenApiWebhook;
import com.aicourse.openapi.model.OpenApiWebhookDelivery;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class OpenApiWebhookServiceImplTest {

    private OpenApiWebhookMapper webhookMapper;
    private OpenApiWebhookDeliveryMapper deliveryMapper;
    private AiAssistantSecretCodec codec;
    private OpenApiWebhookSender sender;
    private OpenApiWebhookServiceImpl service;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), OpenApiWebhook.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), OpenApiWebhookDelivery.class);
        webhookMapper = mock(OpenApiWebhookMapper.class);
        deliveryMapper = mock(OpenApiWebhookDeliveryMapper.class);
        codec = mock(AiAssistantSecretCodec.class);
        sender = mock(OpenApiWebhookSender.class);
        service = new OpenApiWebhookServiceImpl(deliveryMapper, codec, sender, new ObjectMapper());
        ReflectionTestUtils.setField(service, "baseMapper", webhookMapper);
        when(webhookMapper.insert(any(OpenApiWebhook.class))).thenReturn(1);
        when(webhookMapper.updateById(any(OpenApiWebhook.class))).thenReturn(1);
        when(deliveryMapper.insert(any(OpenApiWebhookDelivery.class))).thenReturn(1);
        when(deliveryMapper.updateById(any(OpenApiWebhookDelivery.class))).thenReturn(1);
    }

    @Test
    void createWebhook_validatesUrl_andEncryptsSecret() {
        when(codec.encrypt(anyString())).thenReturn("v1:cipher");
        IssuedWebhook issued = service.createWebhook("LMS 同步", "https://lms.example.edu/hook", "ASSIGNMENT_DUE,GRADE", 7L);
        assertTrue(issued.secret().startsWith("whsec_"));
        ArgumentCaptor<OpenApiWebhook> captor = ArgumentCaptor.forClass(OpenApiWebhook.class);
        verify(webhookMapper).insert(captor.capture());
        assertEquals("v1:cipher", captor.getValue().getSecretCipher());
        assertThrows(BusinessException.class, () -> service.createWebhook("bad", "ftp://x", "*", 1L));
        assertThrows(BusinessException.class, () -> service.createWebhook(" ", "https://x.com", "*", 1L));
    }

    @Test
    void publishEvent_onlyEnqueuesMatchingSubscriptions() {
        OpenApiWebhook match = hook(1L, "ASSIGNMENT_DUE,GRADE");
        OpenApiWebhook wildcard = hook(2L, "*");
        OpenApiWebhook miss = hook(3L, "ANNOUNCEMENT");
        when(webhookMapper.selectList(any(Wrapper.class))).thenReturn(List.of(match, wildcard, miss));
        int queued = service.publishEvent("ASSIGNMENT_DUE", "{\"taskId\":1}");
        assertEquals(2, queued);
        verify(deliveryMapper, times(2)).insert(any(OpenApiWebhookDelivery.class));
        assertTrue(OpenApiWebhookService.sign("secret", "{}").startsWith("sha256="));
    }

    @Test
    void dispatchPending_success_andDeadAfterThreeFailures() {
        OpenApiWebhookDelivery ok = delivery(1L, 0);
        when(deliveryMapper.selectList(any(Wrapper.class))).thenReturn(List.of(ok));
        when(webhookMapper.selectById(1L)).thenReturn(hook(1L, "*"));
        when(codec.decrypt("v1:cipher")).thenReturn("whsec_test");
        when(sender.send(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new OpenApiWebhookSender.SendResult(true, 200, null));
        assertEquals(1, service.dispatchPending());
        assertEquals("SUCCESS", ok.getStatus());
        assertEquals(1, ok.getAttempts());

        OpenApiWebhookDelivery failed = delivery(2L, 2);
        when(deliveryMapper.selectList(any(Wrapper.class))).thenReturn(List.of(failed));
        when(webhookMapper.selectById(2L)).thenReturn(hook(2L, "*"));
        when(sender.send(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new OpenApiWebhookSender.SendResult(false, 500, "HTTP 500"));
        assertEquals(0, service.dispatchPending());
        assertEquals("DEAD", failed.getStatus());
        assertEquals(3, failed.getAttempts());
    }

    private static OpenApiWebhook hook(Long id, String events) {
        OpenApiWebhook h = new OpenApiWebhook();
        h.setId(id);
        h.setIsActive(true);
        h.setEventTypes(events);
        h.setUrl("https://example.com/hook");
        h.setSecretCipher("v1:cipher");
        h.setTenantId(1L);
        return h;
    }

    private static OpenApiWebhookDelivery delivery(Long id, int attempts) {
        OpenApiWebhookDelivery d = new OpenApiWebhookDelivery();
        d.setId(id);
        d.setWebhookId(id);
        d.setEventType("ASSIGNMENT_DUE");
        d.setPayload("{\"eventType\":\"ASSIGNMENT_DUE\",\"data\":{}}");
        d.setStatus("PENDING");
        d.setAttempts(attempts);
        d.setNextRetryAt(LocalDateTime.now().minusSeconds(1));
        return d;
    }
}
