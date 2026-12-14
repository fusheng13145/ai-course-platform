package com.aicourse.identity.api;

import com.aicourse.identity.domain.AuthService;
import com.aicourse.shared.security.ClientInfoResolver;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.testsupport.ControllerTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** VerificationCodeController 接口测试。 */
@WebMvcTest(VerificationCodeController.class)
class VerificationCodeControllerTest extends ControllerTestBase {

    @MockitoBean
    private AuthService authService;
    @MockitoBean
    private ClientInfoResolver clientInfoResolver;

    @Test
    @DisplayName("POST /common/verify-code - 发送验证码成功并返回 code=200")
    void sendVerifyCode_authorized_passes_security() throws Exception {
        when(authService.sendVerificationCode(any(), any(), any())).thenReturn(ApiResponse.success());

        mockMvc.perform(post("/common/verify-code").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"student@example.com\",\"type\":\"FORGOT_PASSWORD\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));

        verify(authService).sendVerificationCode(eq("student@example.com"), eq("FORGOT_PASSWORD"), any());
    }

    @Test
    @DisplayName("POST /common/verify-code - 邮箱为空返回 400")
    void sendVerifyCode_emptyEmail_returns400() throws Exception {
        mockMvc.perform(post("/common/verify-code").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"\",\"type\":\"FORGOT_PASSWORD\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("邮箱不能为空"));
    }

}
