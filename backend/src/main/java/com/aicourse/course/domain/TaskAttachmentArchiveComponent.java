package com.aicourse.course.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.assessment.model.constant.SubmissionStatus;
import com.aicourse.assessment.model.Submission;
import com.aicourse.identity.model.User;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.storage.domain.FileStorageService;
import com.aicourse.assessment.domain.SubmissionService;
import com.aicourse.course.domain.TaskAttachmentArchiveService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.shared.persistence.JsonColumnNormalizer;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 作业附件打包：把某任务下所有非草稿提交的附件打成一个 zip。
 *
 * <p>只做附件聚合，不做内容解密；文件读取统一走 {@link FileStorageService#downloadByUrl}，
 * 因此本地磁盘与 MinIO 两种存储后端共用同一实现。缺失文件跳过并告警，不让单个坏链导致整包失败。</p>
 */
@Slf4j
@Component
public class TaskAttachmentArchiveComponent implements TaskAttachmentArchiveService {

    /** 单次打包上限：避免把全部附件读进内存后拖垮后端。 */
    private static final long MAX_ARCHIVE_BYTES = 200L * 1024 * 1024;

    private final SubmissionService submissionService;
    private final UserService userService;
    private final FileStorageService fileStorageService;

    public TaskAttachmentArchiveComponent(SubmissionService submissionService,
                                          UserService userService,
                                          FileStorageService fileStorageService) {
        this.submissionService = submissionService;
        this.userService = userService;
        this.fileStorageService = fileStorageService;
    }

    @Override
    public ArchiveResult build(Long taskId) {
        List<Submission> submissions = submissionService.list(
                new LambdaQueryWrapper<Submission>()
                        .eq(Submission::getTaskId, taskId)
                        .ne(Submission::getStatus, SubmissionStatus.DRAFT));
        if (submissions.isEmpty()) {
            throw new BusinessException(ApiCode.NOT_FOUND, "该作业暂无提交记录");
        }
        Map<Long, User> students = loadStudents(submissions);
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int fileCount = 0;
        long written = 0;
        try (ZipOutputStream zip = new ZipOutputStream(buffer, StandardCharsets.UTF_8)) {
            for (Submission submission : submissions) {
                List<String> urls = JsonColumnNormalizer.toStringList(submission.getFileUrls());
                for (int i = 0; i < urls.size(); i++) {
                    String url = urls.get(i);
                    if (url == null || url.isBlank()) {
                        continue;
                    }
                    InputStream input = fileStorageService.downloadByUrl(url);
                    if (input == null) {
                        log.warn("附件不存在，跳过：submissionId={}, url={}", submission.getId(), url);
                        continue;
                    }
                    try (InputStream in = input) {
                        zip.putNextEntry(new ZipEntry(entryName(taskId, submission,
                                students.get(submission.getStudentId()), url, i)));
                        byte[] chunk = new byte[8192];
                        int read;
                        while ((read = in.read(chunk)) != -1) {
                            written += read;
                            if (written > MAX_ARCHIVE_BYTES) {
                                throw new BusinessException(ApiCode.BAD_REQUEST,
                                        "附件总量超过 200MB，无法一次性打包下载");
                            }
                            zip.write(chunk, 0, read);
                        }
                        zip.closeEntry();
                        fileCount++;
                    }
                }
            }
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("作业附件打包失败: taskId={}", taskId, e);
            throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, "附件打包失败", e);
        }
        if (fileCount == 0) {
            throw new BusinessException(ApiCode.NOT_FOUND, "该作业暂无附件可下载");
        }
        return new ArchiveResult(buffer.toByteArray(), fileCount);
    }

    private Map<Long, User> loadStudents(List<Submission> submissions) {
        Set<Long> ids = new LinkedHashSet<>();
        for (Submission submission : submissions) {
            if (submission.getStudentId() != null) {
                ids.add(submission.getStudentId());
            }
        }
        Map<Long, User> result = new HashMap<>();
        if (ids.isEmpty()) {
            return result;
        }
        for (User user : userService.listByIds(ids)) {
            result.put(user.getId(), user);
        }
        return result;
    }

    private String entryName(Long taskId, Submission submission, User student,
                             String url, int index) {
        String studentLabel = "student-" + submission.getStudentId();
        if (student != null) {
            String no = student.getStudentId();
            String name = student.getFullName() != null && !student.getFullName().isBlank()
                    ? student.getFullName() : student.getUsername();
            if ((no != null && !no.isBlank()) || (name != null && !name.isBlank())) {
                studentLabel = "student-" + submission.getStudentId() + "-"
                        + sanitize((no == null ? "" : no) + "-" + (name == null ? "" : name));
            }
        }
        return "task-" + taskId + "/" + sanitize(studentLabel)
                + "/submission-" + submission.getId() + "/"
                + (index + 1) + "-" + sanitize(fileName(url));
    }

    private String fileName(String url) {
        try {
            String path = URI.create(url).getPath();
            String name = path.substring(path.lastIndexOf('/') + 1);
            return URLDecoder.decode(name, StandardCharsets.UTF_8);
        } catch (RuntimeException e) {
            log.debug("附件 URL 无法按 URI 解析，回退字符串截取：{}", url);
            return url.substring(url.lastIndexOf('/') + 1);
        }
    }

    private String sanitize(String value) {
        String cleaned = value == null ? "" : value
                .replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_")
                .trim();
        return cleaned.isEmpty() ? "file" : cleaned;
    }
}
