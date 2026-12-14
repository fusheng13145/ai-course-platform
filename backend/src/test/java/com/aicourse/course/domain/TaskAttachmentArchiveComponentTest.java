package com.aicourse.course.domain;

import com.aicourse.assessment.model.constant.SubmissionStatus;
import com.aicourse.assessment.model.Submission;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.storage.domain.FileStorageService;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.TaskAttachmentArchiveService;
import com.aicourse.identity.domain.UserService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TaskAttachmentArchiveComponentTest {

    private final SubmissionService submissionService = mock(SubmissionService.class);
    private final UserService userService = mock(UserService.class);
    private final FileStorageService fileStorageService = mock(FileStorageService.class);
    private final TaskAttachmentArchiveComponent component =
            new TaskAttachmentArchiveComponent(submissionService, userService, fileStorageService);

    @Test
    void buildPacksExistingAttachmentsAndSkipsMissingFiles() throws Exception {
        Submission submission = submission(11L, 7L,
                "[\"/uploads/a.pdf\",\"/uploads/missing.pdf\"]");
        when(submissionService.list(any(Wrapper.class))).thenReturn(List.of(submission));
        when(fileStorageService.downloadByUrl("/uploads/a.pdf"))
                .thenAnswer(inv -> new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)));
        when(fileStorageService.downloadByUrl("/uploads/missing.pdf")).thenReturn(null);
        User student = new User();
        student.setId(7L);
        student.setStudentId("2023001");
        student.setFullName("张三");
        when(userService.listByIds(any())).thenReturn(List.of(student));

        TaskAttachmentArchiveService.ArchiveResult result = component.build(1L);

        assertEquals(1, result.fileCount());
        List<String> names = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(
                new ByteArrayInputStream(result.bytes()), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                names.add(entry.getName());
                byte[] content = zip.readAllBytes();
                assertEquals("hello", new String(content, StandardCharsets.UTF_8));
            }
        }
        assertEquals(1, names.size());
        assertTrue(names.get(0).startsWith("task-1/student-7-2023001-张三/submission-11/1-a.pdf"));
    }

    @Test
    void buildRejectsTaskWithoutAttachments() {
        Submission submission = submission(11L, 7L, "[]");
        when(submissionService.list(any(Wrapper.class))).thenReturn(List.of(submission));

        BusinessException error = assertThrows(BusinessException.class, () -> component.build(1L));

        assertTrue(error.getMessage().contains("暂无附件"));
    }

    @Test
    void buildRejectsTaskWithoutSubmissions() {
        when(submissionService.list(any(Wrapper.class))).thenReturn(List.of());

        BusinessException error = assertThrows(BusinessException.class, () -> component.build(1L));

        assertTrue(error.getMessage().contains("暂无提交"));
    }

    private Submission submission(Long id, Long studentId, String fileUrls) {
        Submission submission = new Submission();
        submission.setId(id);
        submission.setTaskId(1L);
        submission.setStudentId(studentId);
        submission.setStatus(SubmissionStatus.SUBMITTED);
        submission.setFileUrls(fileUrls);
        return submission;
    }
}
