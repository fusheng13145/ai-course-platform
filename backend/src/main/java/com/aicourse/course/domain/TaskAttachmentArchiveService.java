package com.aicourse.course.domain;

/**
 * 作业附件打包门面：控制器只依赖本接口，不直接触达 {@code service.component} 内部组件。
 */
public interface TaskAttachmentArchiveService {

    ArchiveResult build(Long taskId);

    /** 打包结果：zip 字节与成功写入的文件数。 */
    record ArchiveResult(byte[] bytes, int fileCount) {
    }
}
