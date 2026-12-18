package com.aicourse.ai.api;

import com.aicourse.ai.api.dto.NetworkCalcGenerateDTO;
import com.aicourse.ai.api.dto.NetworkCalcGradeDTO;
import com.aicourse.ai.api.dto.NetworkHintDTO;
import com.aicourse.ai.application.NetworkTutorService;
import com.aicourse.ai.model.AiCallContext;
import com.aicourse.ai.model.NetworkCalcGradeVO;
import com.aicourse.ai.model.NetworkCalcProblemVO;
import com.aicourse.ai.model.NetworkHintVO;
import com.aicourse.ai.model.NetworkMisconceptionVO;
import com.aicourse.ai.model.NetworkTroubleshootingVO;
import com.aicourse.shared.security.AIAccessSupport;
import com.aicourse.shared.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.concurrent.Callable;

/**
 * 《计算机网络》学科纵深入口（X-05）：误解库、协议排错案例、三级分层提示、计算题步骤评分。
 * 嵌入既有 AI 助教页使用，不新增独立扩展页面。
 */
@RestController
@RequestMapping("/ai/network")
@PreAuthorize("isAuthenticated()")
@Tag(name = "AI 助教-计算机网络纵深", description = "误解库、协议排错案例、分层提示与计算题步骤评分")
public class NetworkTutorController {

    private final NetworkTutorService tutorService;
    private final AIAccessSupport aiAccessSupport;

    public NetworkTutorController(NetworkTutorService tutorService, AIAccessSupport aiAccessSupport) {
        this.tutorService = tutorService;
        this.aiAccessSupport = aiAccessSupport;
    }

    @GetMapping("/misconceptions")
    @Operation(summary = "计网高频误解库", description = "按关键词检索 Top 20 误解条目；q 为空返回全部")
    public ApiResponse<List<NetworkMisconceptionVO>> misconceptions(@RequestParam(required = false) String q) {
        return ApiResponse.success(tutorService.misconceptions(q));
    }

    @GetMapping("/troubleshooting")
    @Operation(summary = "协议排错案例", description = "按关键词检索分层排错案例；q 为空返回全部")
    public ApiResponse<List<NetworkTroubleshootingVO>> troubleshooting(@RequestParam(required = false) String q) {
        return ApiResponse.success(tutorService.troubleshooting(q));
    }

    @PostMapping("/hints")
    @Operation(summary = "按层级展开提示", description = "L1 思路 / L2 关键步骤 / L3 完整解析；使用真实 LLM 与课程证据接地并记录提示层级")
    public Callable<ApiResponse<NetworkHintVO>> hint(@Valid @RequestBody NetworkHintDTO body, Authentication auth) {
        final Long userId = auth != null ? (Long) auth.getPrincipal() : null;
        final Long courseId = body.getCourseId();
        final String question = body.getQuestion();
        final int level = body.getLevel() == null ? 1 : body.getLevel();
        return () -> {
            if (courseId != null) {
                aiAccessSupport.assertCourseReadable(courseId, auth);
            }
            return AiCallContext.run(userId, courseId, "HINT_L" + level,
                    () -> ApiResponse.success(tutorService.generateHint(question, courseId, level, userId)));
        };
    }

    @PostMapping("/calc/generate")
    @Operation(summary = "生成计网计算题", description = "子网划分 SUBNET 或滑动窗口 SLIDING_WINDOW，仅返回题干与步骤要求")
    public ApiResponse<NetworkCalcProblemVO> generateCalc(@Valid @RequestBody NetworkCalcGenerateDTO body) {
        return ApiResponse.success(tutorService.generateProblem(body.getType(), body.getSeed()));
    }

    @PostMapping("/calc/grade")
    @Operation(summary = "计算题步骤评分", description = "按步骤给分并输出错因分类；不依赖模型判分")
    public ApiResponse<NetworkCalcGradeVO> gradeCalc(@Valid @RequestBody NetworkCalcGradeDTO body) {
        return ApiResponse.success(tutorService.gradeProblem(body.getType(), body.getParams(), body.getAnswers()));
    }
}