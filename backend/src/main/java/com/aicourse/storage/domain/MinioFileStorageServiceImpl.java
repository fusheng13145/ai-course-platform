package com.aicourse.storage.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;


import com.aicourse.shared.persistence.StorageLayout;
import com.aicourse.storage.domain.FileStorageService;
import io.minio.GetObjectArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * MinIO 对象存储文件存储实现
 *
 * <p>默认启用（minio.enabled=true，未配置时也按启用处理）；启用后取代本地实现，
 * 文件上传/删除均通过 MinIO SDK 进行。历史本地文件只读兼容：MinIO 未命中时按
 * {@code /uploads/<key>} 回退到旧本地存储根，避免切换后旧 URL 立即失效。</p>
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "minio.enabled", havingValue = "true")
public class MinioFileStorageServiceImpl implements FileStorageService {


    private final MinioClient minioClient;

    @Value("${minio.bucket:aicourse-uploads}")
    private String bucket;

    /** 项目级对象前缀：多项目共用一个 bucket 时隔离对象名；历史无前缀对象读取自动回退。 */
    @Value("${app.namespace.object-prefix:aicourse-platform/}")
    private String objectPrefix;

    /** 历史本地根：仅用于 MinIO 未命中时的只读兼容，不参与新上传。 */
    @Value("${file.upload-dir:}")
    private String uploadDir;

    public MinioFileStorageServiceImpl(MinioClient minioClient) {
        this.minioClient = minioClient;
    }


    /** 上传对象存储文件存储 */
    @Override
    public String upload(String objectName, InputStream inputStream, String contentType, long size) {
        String physicalName = physicalName(objectName);
        try {
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(physicalName)
                    .stream(inputStream, size, -1)
                    .contentType(contentType)
                    .build());
            log.info("MinIO 文件上传成功: {}（逻辑名={}）", physicalName, objectName);
            // 落库仍是逻辑名：URL 不携带命名空间，迁移项目前缀时无需改历史数据。
            return objectName;
        } catch (Exception e) {
            log.error("MinIO 文件上传失败: {} - {}", physicalName, e.getMessage());
            throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, "MinIO 文件上传失败", e);
        }
    }


    /** 下载对象存储文件存储 */
    @Override
    public InputStream download(String objectName) {
        String physicalName = physicalName(objectName);
        try {
            return minioClient.getObject(GetObjectArgs.builder()
                    .bucket(bucket)
                    .object(physicalName)
                    .build());
        } catch (Exception e) {
            // 兼容命名空间引入前上传的对象：物理名找不到时回退原始对象名。
            if (physicalName.equals(objectName)) {
                log.error("MinIO 文件下载失败: {} - {}", physicalName, e.getMessage());
                throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, "MinIO 文件下载失败", e);
            }
            try {
                return minioClient.getObject(GetObjectArgs.builder()
                        .bucket(bucket)
                        .object(objectName)
                        .build());
            } catch (Exception legacyFailure) {
                log.error("MinIO 文件下载失败: {} / {} - {}", physicalName, objectName, legacyFailure.getMessage());
                throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, "MinIO 文件下载失败", e);
            }
        }
    }


    /** 删除对象存储文件存储 */
    @Override
    public boolean delete(String objectName) {
        String physicalName = physicalName(objectName);
        try {
            minioClient.removeObject(RemoveObjectArgs.builder()
                    .bucket(bucket)
                    .object(physicalName)
                    .build());
            // 命名空间引入前上传的同名对象也一并清理，避免删除后遗留孤儿文件。
            if (!physicalName.equals(objectName)) {
                minioClient.removeObject(RemoveObjectArgs.builder()
                        .bucket(bucket)
                        .object(objectName)
                        .build());
            }
            log.info("MinIO 文件删除成功: {}", physicalName);
            return true;
        } catch (Exception e) {
            log.error("MinIO 文件删除失败: {} - {}", physicalName, e.getMessage());
            return false;
        }
    }

    /** 逻辑对象名 → 项目命名空间下的物理对象名；已带前缀时不重复拼接。 */
    private String physicalName(String objectName) {
        if (objectName == null || objectPrefix == null || objectPrefix.isBlank()
                || objectName.startsWith(objectPrefix)) {
            return objectName;
        }
        return objectPrefix + objectName;
    }

    /**
     * 按落库 URL 读取：优先 MinIO；对象不存在时回退历史本地文件（只读）。
     * 新上传不会写本地，因此回退只解决切换前的存量 URL。
     */
    @Override
    public InputStream downloadByUrl(String storedUrl) {
        String key = StorageLayout.objectKey(storedUrl);
        if (key == null) {
            return null;
        }
        try {
            return download(key);
        } catch (RuntimeException minioFailure) {
            Path fallback = StorageLayout.resolveUrl(uploadDir, storedUrl);
            if (fallback != null && Files.isRegularFile(fallback)) {
                try {
                    log.warn("MinIO 未命中，回退历史本地文件: {}", key);
                    return Files.newInputStream(fallback);
                } catch (IOException e) {
                    throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, "历史本地文件读取失败: " + key, e);
                }
            }
            log.warn("MinIO 对象不存在，且无历史本地文件: {}", key);
            return null;
        }
    }

    /** 删除时同时清理 MinIO 对象与历史本地文件，任一成功即视为已清理。 */
    @Override
    public boolean deleteByUrl(String storedUrl) {
        String key = StorageLayout.objectKey(storedUrl);
        if (key == null) {
            return false;
        }
        boolean minioDeleted = delete(key);
        boolean localDeleted = StorageLayout.deleteByUrl(uploadDir, storedUrl);
        return minioDeleted || localDeleted;
    }
}
