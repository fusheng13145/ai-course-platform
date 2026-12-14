package com.aicourse.storage.api;

import com.aicourse.shared.persistence.UploadMagic;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.storage.domain.FileStorageService;
import com.aicourse.storage.domain.FileVirusScanService;
import com.aicourse.storage.model.UploadResultVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 通用文件上传端点：鉴权、扩展名白名单 + 文件头校验 + 病毒扫描后再落盘。 */
@Slf4j
@RestController
@RequestMapping("/common")
@Tag(name = "文件上传")
public class CommonUploadController {

    /** 允许上传的文件扩展名白名单（小写），杜绝 .html/.svg/.js 等存储型 XSS / Webshell 风险。 */
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            ".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp",
            ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx",
            ".txt", ".csv", ".md", ".zip", ".rar", ".7z",
            ".mp3", ".mp4", ".avi", ".mov"
    );

    /** 通用上传单文件上限，与 ResourceController 的 50MB 口径一致。 */
    private static final long MAX_FILE_SIZE = 50L * 1024 * 1024;

    private final FileStorageService fileStorageService;
    private final FileVirusScanService fileVirusScanService;

    public CommonUploadController(FileStorageService fileStorageService,
                                  FileVirusScanService fileVirusScanService) {
        this.fileStorageService = fileStorageService;
        this.fileVirusScanService = fileVirusScanService;
    }

    /**
     * 扩展名白名单 + 文件头魔数校验；返回错误文案，合法返回 null。
     */
    private String validateFile(MultipartFile file, String ext) {
        if (file.getSize() > MAX_FILE_SIZE) {
            return "文件大小不能超过50MB";
        }
        try {
            String magic = UploadMagic.detect(UploadMagic.readHeader(file));
            if (!UploadMagic.matchesExtension(ext, magic)) {
                return "文件内容与扩展名不符，已拒绝上传";
            }
        } catch (java.io.IOException e) {
            log.error("读取上传文件头失败: {}", e.getMessage(), e);
            return "读取上传文件失败";
        }
        return null;
    }

    private static boolean isAllowedExtension(String ext) {
        return ext != null && ALLOWED_EXTENSIONS.contains(ext.toLowerCase());
    }

    /** 从原始文件名中提取扩展名，不合法返回空字符串。 */
    private static String extractSafeExt(String originalName) {
        if (originalName == null || !originalName.contains(".")) return "";
        String ext = originalName.substring(originalName.lastIndexOf("."));
        return isAllowedExtension(ext) ? ext : "";
    }

    /** 单文件上传（委托 FileStorageService，支持本地/MinIO 透明切换）。 */
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/upload")
    @Operation(summary = "通用上传", description = "鉴权后上传单个文件，返回可访问 URL")
    public ApiResponse<Map<String, String>> uploadFile(@RequestParam("file") MultipartFile file) {
        if (file.isEmpty()) {
            return ApiResponse.error(ApiCode.BAD_REQUEST, "上传文件不能为空");
        }

        String originalName = file.getOriginalFilename();
        String safeName = originalName != null ? originalName : "未命名文件";
        String ext = extractSafeExt(originalName);
        if (ext.isEmpty()) {
            return ApiResponse.error(ApiCode.BAD_REQUEST, "不支持的文件类型: " +
                    (originalName != null && originalName.contains(".")
                            ? originalName.substring(originalName.lastIndexOf(".")) : "无后缀"));
        }
        String validationError = validateFile(file, ext);
        if (validationError != null) {
            return ApiResponse.error(ApiCode.BAD_REQUEST, validationError);
        }
        try {
            fileVirusScanService.scanOrThrow(file, safeName);
        } catch (BusinessException e) {
            log.warn("通用上传被病毒扫描拒绝: file={}, code={}, reason={}", safeName, e.getCode(), e.getMessage());
            return ApiResponse.error(e.getCode(), e.getMessage());
        }

        String objectName = UUID.randomUUID() + ext;
        try {
            String stored = fileStorageService.upload(objectName,
                    file.getInputStream(), file.getContentType(), file.getSize());
            log.info("文件上传成功: {} (original={}, size={})", stored, safeName, file.getSize());
            return ApiResponse.success(Map.of(
                    "url", "/uploads/" + stored,
                    "fileName", safeName,
                    "size", String.valueOf(file.getSize())
            ));
        } catch (Exception e) {
            log.error("文件上传失败: {}", objectName, e);
            return ApiResponse.error(ApiCode.INTERNAL_SERVER_ERROR, "上传失败，请稍后重试");
        }
    }

    /** 批量文件上传：逐项独立校验与落盘，单文件失败不影响其余项。 */
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/upload/batch")
    @Operation(summary = "批量通用上传", description = "逐项返回 url/fileName/size 或 error")
    public ApiResponse<List<UploadResultVO>> uploadBatch(@RequestParam("files") List<MultipartFile> files) {
        List<UploadResultVO> results = new ArrayList<>();
        for (MultipartFile file : files) {
            if (file.isEmpty()) continue;

            String originalName = file.getOriginalFilename();
            String safeName = originalName != null ? originalName : "未命名文件";
            String ext = extractSafeExt(originalName);
            if (ext.isEmpty()) {
                results.add(new UploadResultVO("", safeName, "0", "不支持的文件类型"));
                continue;
            }
            String validationError = validateFile(file, ext);
            if (validationError != null) {
                results.add(new UploadResultVO("", safeName, "0", validationError));
                continue;
            }
            try {
                fileVirusScanService.scanOrThrow(file, safeName);
            } catch (BusinessException e) {
                log.warn("批量上传被病毒扫描拒绝: file={}, code={}, reason={}", safeName, e.getCode(), e.getMessage());
                results.add(new UploadResultVO("", safeName, "0", e.getMessage()));
                continue;
            }

            String objectName = UUID.randomUUID() + ext;
            try {
                String stored = fileStorageService.upload(objectName,
                        file.getInputStream(), file.getContentType(), file.getSize());
                results.add(new UploadResultVO("/uploads/" + stored,
                        safeName, String.valueOf(file.getSize())));
            } catch (Exception e) {
                log.error("批量上传失败: {}", objectName, e);
                // 不把存储层/IO 异常细节回给客户端（可能含路径、桶名、内部实现信息）。
                results.add(new UploadResultVO("", safeName, "0", "上传失败，请稍后重试"));
            }
        }
        return ApiResponse.success(results);
    }
}
