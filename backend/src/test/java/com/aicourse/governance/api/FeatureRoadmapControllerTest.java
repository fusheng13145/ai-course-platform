package com.aicourse.governance.api;

import com.aicourse.testsupport.ControllerTestBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** FeatureRoadmapController 接口测试。 */
@WebMvcTest(FeatureRoadmapController.class)
class FeatureRoadmapControllerTest extends ControllerTestBase {

    @Test
    @DisplayName("GET /common/feature-roadmap - 返回功能路线图且 code=200")
    void featureRoadmap_authorized_passes_security() throws Exception {
        mockMvc.perform(get("/common/feature-roadmap"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.version").value("1.0.0"))
                .andExpect(jsonPath("$.data.features").isArray());
    }
}
