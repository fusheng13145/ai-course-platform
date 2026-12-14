package com.aicourse.governance.api;

import com.aicourse.governance.model.FeatureItemVO;
import com.aicourse.governance.model.FeatureRoadmapVO;
import com.aicourse.shared.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 功能路线图端点（沿用历史 {@code /common} 路径）。 */
@RestController
@RequestMapping("/common")
@Tag(name = "功能路线图")
public class FeatureRoadmapController {

    @GetMapping("/feature-roadmap")
    @Operation(summary = "获取功能路线图", description = "返回当前版本与功能完成度")
    public ApiResponse<FeatureRoadmapVO> featureRoadmap() {
        List<FeatureItemVO> features = List.of(
                new FeatureItemVO("课程管理", "done"),
                new FeatureItemVO("班级管理", "done"),
                new FeatureItemVO("用户管理", "done"),
                new FeatureItemVO("AI课程", "partial"),
                new FeatureItemVO("AI助手", "partial")
        );
        return ApiResponse.success(new FeatureRoadmapVO("1.0.0", features));
    }
}
