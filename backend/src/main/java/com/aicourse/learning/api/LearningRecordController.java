package com.aicourse.learning.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.validation.Valid;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.learning.api.dto.LearningRecordSaveDTO;
import com.aicourse.learning.model.LearningProgressVOs;
import com.aicourse.learning.model.LearningRecord;
import com.aicourse.learning.domain.LearningRecordService;
import com.aicourse.learning.model.DailyLearningStatVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 学习记录接口控制器
 */
@RestController
@RequestMapping("/learning-records")
@Tag(name = "学习记录")
public class LearningRecordController {

    private static final Logger log = LoggerFactory.getLogger(LearningRecordController.class);

    private final LearningRecordService learningRecordService;
    private final com.aicourse.learning.application.StudentLearningApplicationService
            studentLearningApplicationService;

    public LearningRecordController(LearningRecordService learningRecordService,
                                    com.aicourse.learning.application.StudentLearningApplicationService
                                            studentLearningApplicationService) {
        this.learningRecordService = learningRecordService;
        this.studentLearningApplicationService = studentLearningApplicationService;
    }

    /**
     * 新增学习记录（学生/管理员权限）
     * <p>入参只接受行为字段：{@code userId} 恒取登录用户（不可把学时记到别人账上），
     * {@code id}／{@code createdAt} 由服务端生成。</p>
     * @param dto 学习记录信息
     * @param auth 认证信息
     * @return 新增记录数据
     */
    @PostMapping
    @PreAuthorize("hasAnyRole('STUDENT','ADMIN')")
    public ApiResponse<LearningProgressVOs.RecordVO> record(@Valid @RequestBody LearningRecordSaveDTO dto, Authentication auth) {
        LearningRecord record = dto.toEntity();
        record.setUserId((Long) auth.getPrincipal());
        learningRecordService.save(record);
        return ApiResponse.success("记录成功", LearningProgressVOs.RecordVO.from(record));
    }

    /**
     * 查询当前用户的所有学习记录
     * @param auth 认证信息
     * @return 学习记录列表
     */
    @GetMapping
    public ApiResponse<List<LearningProgressVOs.RecordVO>> myRecords(Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        return ApiResponse.success(studentLearningApplicationService.myRecords(userId));
    }

    /**
     * 获取当前用户学习统计数据
     * @param auth 认证信息
     * @return 统计数据
     */
    @GetMapping("/stats")
    public ApiResponse<Map<String, Object>> getStats(Authentication auth) {
        Long userId = (Long) auth.getPrincipal();
        Map<String, Object> stats = learningRecordService.getLearningStats(userId);
        return ApiResponse.success(stats);
    }

    /**
     * 获取当前用户学习趋势数据
     * @param auth 认证信息
     * @param days 天数（默认7天）
     * @return 趋势数据列表
     */
    @GetMapping("/trend")
    public ApiResponse<List<DailyLearningStatVO>> getTrend(
            Authentication auth,
            @RequestParam(defaultValue = "7") int days) {
        Long userId = (Long) auth.getPrincipal();
        List<DailyLearningStatVO> trend = learningRecordService.getLearningTrend(userId, days);
        return ApiResponse.success(trend);
    }

    /**
     * 获取当前用户月度学习数据（用于日历）
     * @param auth 认证信息
     * @param year 年份
     * @param month 月份
     * @return 每日学习数据
     */
    @GetMapping("/calendar")
    public ApiResponse<List<DailyLearningStatVO>> getCalendarData(
            Authentication auth,
            @RequestParam int year,
            @RequestParam int month) {
        Long userId = (Long) auth.getPrincipal();
        List<DailyLearningStatVO> calendarData = learningRecordService.getMonthlyLearningData(userId, year, month);
        return ApiResponse.success(calendarData);
    }
}
