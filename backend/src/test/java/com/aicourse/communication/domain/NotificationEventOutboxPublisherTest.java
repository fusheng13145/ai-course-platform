package com.aicourse.communication.domain;

import com.aicourse.communication.model.NotificationEventOutbox;
import com.aicourse.communication.infrastructure.NotificationEventOutboxMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NotificationEventOutboxPublisherTest {

    private final NotificationEventOutboxMapper mapper = mock(NotificationEventOutboxMapper.class);
    private final NotificationEventOutboxPublisher publisher =
            new NotificationEventOutboxPublisher(mapper, new ObjectMapper());

    @Test
    void publish_persistsTypedEventAndDedupeKey() {
        publisher.publish(new NotificationEvent.TaskCreated(10L, "作业一", 5L), "TASK_CREATED:5");

        ArgumentCaptor<NotificationEventOutbox> captor = ArgumentCaptor.forClass(NotificationEventOutbox.class);
        verify(mapper).insert(captor.capture());
        NotificationEventOutbox row = captor.getValue();
        assertEquals("TASK_CREATED", row.getEventType());
        assertEquals("TASK_CREATED:5", row.getDedupeKey());
        assertEquals("PENDING", row.getStatus());
        assertEquals(0, row.getAttempts());
        assertTrue(row.getPayload().contains("\"courseId\":10"));
        assertTrue(row.getPayload().contains("\"taskId\":5"));
    }

    @Test
    void publish_duplicateKeyIsSwallowedForIdempotency() {
        when(mapper.insert(any(NotificationEventOutbox.class)))
                .thenThrow(new DuplicateKeyException("uk_outbox_type_dedupe"));

        assertDoesNotThrow(() ->
                publisher.publish(new NotificationEvent.ExamPublished(3L, "期中", 9L), "EXAM_PUBLISHED:9"));
    }

    @Test
    void fromPayload_roundTripsAllFields() {
        NotificationEvent event = NotificationEvent.fromPayload("SUBMISSION_GRADED",
                java.util.Map.of("studentId", 7, "taskTitle", "实验一", "submissionId", 12));

        assertEquals(NotificationEventType.SUBMISSION_GRADED, event.type());
        NotificationEvent.SubmissionGraded graded = (NotificationEvent.SubmissionGraded) event;
        assertEquals(7L, graded.studentId());
        assertEquals("实验一", graded.taskTitle());
        assertEquals(12L, graded.submissionId());
    }

    @Test
    void fromPayload_unknownTypeRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> NotificationEvent.fromPayload("NOT_A_REAL_EVENT", java.util.Map.of()));
    }
}
