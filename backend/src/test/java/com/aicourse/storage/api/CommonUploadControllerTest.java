package com.aicourse.storage.api;

import com.aicourse.storage.domain.FileVirusScanService;
import com.aicourse.testsupport.ControllerTestBase;
import com.aicourse.storage.domain.FileStorageService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.io.InputStream;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** CommonUploadController 单文件上传接口测试。 */
@WebMvcTest(CommonUploadController.class)
class CommonUploadControllerTest extends ControllerTestBase {

    @MockitoBean
    private FileStorageService fileStorageService;
    @MockitoBean
    private FileVirusScanService fileVirusScanService;

    @Test
    @DisplayName("POST /common/upload - 上传合法图片文件成功")
    void uploadFile_validPng_success() throws Exception {
        when(fileStorageService.upload(anyString(), any(InputStream.class), any(), anyLong()))
                .thenReturn("test-uuid.png");

        MockMultipartFile file = new MockMultipartFile(
                "file", "test.png", "image/png",
                new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});

        mockMvc.perform(multipart("/common/upload").file(file)
                        .with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.url").value("/uploads/test-uuid.png"))
                .andExpect(jsonPath("$.data.fileName").value("test.png"));
    }

    @Test
    @DisplayName("POST /common/upload - 上传非法扩展名被拒绝")
    void uploadFile_invalidExt_returns400() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "evil.html", "text/html", "<script>alert(1)</script>".getBytes());

        mockMvc.perform(multipart("/common/upload").file(file)
                        .with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("不支持的文件类型")));

        verify(fileStorageService, never()).upload(anyString(), any(), any(), anyLong());
    }

    @Test
    @DisplayName("POST /common/upload - 空文件返回错误")
    void uploadFile_emptyFile_returns400() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "empty.txt", "text/plain", new byte[0]);

        mockMvc.perform(multipart("/common/upload").file(file)
                        .with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("上传文件不能为空"));

        verify(fileStorageService, never()).upload(anyString(), any(), any(), anyLong());
    }

    @Test
    @DisplayName("POST /common/upload - FileStorageService 异常返回 500")
    void uploadFile_storageError_returns500() throws Exception {
        when(fileStorageService.upload(anyString(), any(InputStream.class), any(), anyLong()))
                .thenThrow(new RuntimeException("磁盘已满"));

        MockMultipartFile file = new MockMultipartFile(
                "file", "test.png", "image/png",
                new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});

        mockMvc.perform(multipart("/common/upload").file(file)
                        .with(withUser(1L, "STUDENT", "TEACHER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("上传失败")));
    }

}
