package com.aicourse.communication.api;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.communication.model.command.InterventionCloseDTO;
import com.aicourse.communication.model.command.InterventionCreateDTO;
import com.aicourse.communication.domain.InterventionService;
import com.aicourse.communication.model.InterventionPracticeQuestionVO;
import com.aicourse.communication.model.InterventionRetestVO;
import com.aicourse.communication.model.InterventionVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 学情干预闭环（L1-11）：教师发起/复核，学生接收通知并完成加练。
 *
 * <p>教师侧只允许课程负责人；学生侧只返回本人记录，按 ID 读取加练题也校验归属。</p>
 */
@Tag(name = "学情干预", description = "风险学生干预发起、复核关闭与加练题")
@RestController
@RequestMapping("/interventions")
public class InterventionController {

    private final InterventionService interventionService;

    public InterventionController(InterventionService interventionService) {
        this.interventionService = interventionService;
    }

    @GetMapping
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "课程干预列表", description = "教师查看自己课程的干预记录；dueOnly=true 只看已到复核时间的 OPEN 记录")
    public ApiResponse<List<InterventionVO>> list(
            @Parameter(description = "课程ID") @RequestParam Long courseId,
            @Parameter(description = "状态：OPEN/CLOSED，缺省全部") @RequestParam(required = false) String status,
            @Parameter(description = "只看待复核") @RequestParam(defaultValue = "false") boolean dueOnly,
            Authentication auth) {
        return ApiResponse.success(interventionService.listForCourse(
                (Long) auth.getPrincipal(), courseId, status, dueOnly));
    }

    @PostMapping
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "发起干预", description = "风险等级由服务端快照；PRACTICE 自动派 3-5 道题并发站内通知")
    public ApiResponse<InterventionVO> create(@Valid @RequestBody InterventionCreateDTO dto,
                                              Authentication auth) {
        return ApiResponse.success(interventionService.create((Long) auth.getPrincipal(), dto));
    }

    @PatchMapping("/{id}/close")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "关闭干预", description = "必须填写复核结论；重复关闭幂等返回原记录")
    public ApiResponse<InterventionVO> close(@Parameter(description = "干预ID") @PathVariable Long id,
                                             @Valid @RequestBody InterventionCloseDTO dto,
                                             Authentication auth) {
        return ApiResponse.success(interventionService.close(
                (Long) auth.getPrincipal(), id, dto.getConclusion()));
    }

    @GetMapping("/{id}/retest")
    @PreAuthorize("hasRole('TEACHER')")
    @Operation(summary = "干预再测证据", description = "汇总该干预发起后学生在本课程的练习提交次数、答对次数与覆盖知识点，仅课程负责人可查")
    public ApiResponse<InterventionRetestVO> retest(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success(interventionService.retestEvidence((Long) auth.getPrincipal(), id));
    }

    @GetMapping("/my")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "我的干预记录", description = "学生本人按课程查看教师发起的干预")
    public ApiResponse<List<InterventionVO>> my(
            @Parameter(description = "课程ID") @RequestParam Long courseId,
            Authentication auth) {
        return ApiResponse.success(interventionService.listForStudent(
                (Long) auth.getPrincipal(), courseId));
    }

    @GetMapping("/{id}/practice")
    @PreAuthorize("hasRole('STUDENT')")
    @Operation(summary = "干预加练题", description = "只返回本人 PRACTICE 干预的题目，不含答案")
    public ApiResponse<List<InterventionPracticeQuestionVO>> practice(@PathVariable Long id,
                                                                      Authentication auth) {
        return ApiResponse.success(interventionService.practiceQuestions(
                (Long) auth.getPrincipal(), id));
    }
}
