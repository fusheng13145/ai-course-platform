package com.aicourse.communication.domain;

import com.aicourse.communication.model.NotificationEventOutbox;
import com.aicourse.communication.domain.NotificationEvent;
import com.aicourse.communication.infrastructure.NotificationEventOutboxMapper;
import com.aicourse.communication.domain.NotificationService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotificationOutboxDispatcherTest {

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                NotificationEventOutbox.class);
    }

    private final NotificationEventOutboxMapper mapper = mock(NotificationEventOutboxMapper.class);
    private final NotificationService notificationService = mock(NotificationService.class);

    private NotificationOutboxDispatcher dispatcher(int maxAttempts) {
        return new NotificationOutboxDispatcher(mapper, notificationService, new ObjectMapper(),
                true, 1, maxAttempts);
    }

    private NotificationEventOutbox row(long id, int attempts) {
        NotificationEventOutbox row = new NotificationEventOutbox();
        row.setId(id);
        row.setEventType("TASK_CREATED");
        row.setPayload("{\"courseId\":10,\"taskTitle\":\"作业\",\"taskId\":5}");
        row.setStatus("PENDING");
        row.setAttempts(attempts);
        return row;
    }

    @Test
    void dispatch_successMarksSent() {
        when(mapper.update(isNull(), any())).thenReturn(1);

        dispatcher(5).dispatchOne(row(1L, 0));

        verify(notificationService).handleEvent(any(NotificationEvent.class));
        ArgumentCaptor<Wrapper> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper, times(2)).update(isNull(), captor.capture());
        assertTrue(hasSetValue(captor.getAllValues().get(1), "SENT"),
                "第二次更新应为 SENT，实际=" + values(captor.getAllValues().get(1)));
    }

    @Test
    void dispatch_failureAtLimitMarksDead() {
        when(mapper.update(isNull(), any())).thenReturn(1);
        doThrow(new IllegalStateException("db down"))
                .when(notificationService).handleEvent(any());

        dispatcher(2).dispatchOne(row(1L, 1));

        ArgumentCaptor<Wrapper> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper, times(2)).update(isNull(), captor.capture());
        assertTrue(hasSetValue(captor.getAllValues().get(1), "DEAD"),
                "达到上限应进入 DEAD，实际=" + values(captor.getAllValues().get(1)));
    }

    @Test
    void dispatch_poisonPayloadMarksDeadWithoutCallingHandler() {
        NotificationEventOutbox poison = row(2L, 0);
        poison.setEventType("");
        when(mapper.update(isNull(), any())).thenReturn(1);

        dispatcher(5).dispatchOne(poison);

        verify(notificationService, never()).handleEvent(any());
        ArgumentCaptor<Wrapper> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper, times(2)).update(isNull(), captor.capture());
        assertTrue(hasSetValue(captor.getAllValues().get(1), "DEAD"),
                "毒消息应进入 DEAD，实际=" + values(captor.getAllValues().get(1)));
    }

    private static boolean hasSetValue(Wrapper<?> wrapper, String expected) {
        return values(wrapper).stream().anyMatch(value -> expected.equals(String.valueOf(value)));
    }

    private static java.util.Collection<Object> values(Wrapper<?> wrapper) {
        return ((com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) wrapper)
                .getParamNameValuePairs().values();
    }
}
