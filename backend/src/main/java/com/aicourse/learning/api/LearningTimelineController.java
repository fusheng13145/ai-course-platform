package com.aicourse.learning.api;

import com.aicourse.shared.web.ApiResponse;
import com.aicourse.learning.domain.LearningTimelineService;
import com.aicourse.learning.model.LearningTimelineVO;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 学习轨迹时间线（L1-10）：学生按课程 + 自然日回看自己的学习行为，并可导出 CSV。
 *
 * <p>只返回当前登录学生自己的数据；课程维度仅用于筛选，不额外放大可见范围。</p>
 */
@Tag(name = "学习轨迹", description = "学生按日回看学习行为并导出 CSV")
@RestController
@RequestMapping("/learning/events")
public class LearningTimelineController {

    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final LearningTimelineService timelineService;

    public LearningTimelineController(LearningTimelineService timelineService) {
        this.timelineService = timelineService;
    }

    /** 时间线：date 缺省为服务器当天，格式 yyyy-MM-dd。 */
    @GetMapping("/timeline")
    @PreAuthorize("hasAnyRole('STUDENT','ADMIN')")
    public ApiResponse<LearningTimelineVO> timeline(
            @RequestParam Long courseId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            Authentication auth) {
        return ApiResponse.success(timelineService.timeline((Long) auth.getPrincipal(), courseId, date));
    }

    /** 导出当天轨迹 CSV（UTF-8 BOM，Excel 直接打开不乱码）。 */
    @GetMapping("/timeline/export")
    @PreAuthorize("hasAnyRole('STUDENT','ADMIN')")
    public ResponseEntity<byte[]> export(
            @RequestParam Long courseId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            Authentication auth) {
        LearningTimelineVO timeline =
                timelineService.timeline((Long) auth.getPrincipal(), courseId, date);
        StringBuilder csv = new StringBuilder("\uFEFF");
        csv.append("时间,事件类型,标题,说明,时长(秒),目标类型,目标ID\n");
        for (LearningTimelineVO.Event event : timeline.events()) {
            csv.append(cell(event.occurredAt() != null ? event.occurredAt().toString().replace('T', ' ') : ""))
                    .append(',').append(cell(LearningTimelineVO.typeLabel(event.eventType())))
                    .append(',').append(cell(event.title()))
                    .append(',').append(cell(event.detail()))
                    .append(',').append(event.durationSeconds() != null ? event.durationSeconds() : "")
                    .append(',').append(cell(event.targetType()))
                    .append(',').append(event.targetId() != null ? event.targetId() : "")
                    .append('\n');
        }
        String fileName = "学习轨迹-" + courseId + "-" + timeline.date().format(FILE_DATE) + ".csv";
        String encoded = java.net.URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** CSV 单元格：逗号/引号/换行统一加引号转义。 */
    private static String cell(Object value) {
        String text = value == null ? "" : String.valueOf(value);
        if (text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r")) {
            return '"' + text.replace("\"", "\"\"") + '"';
        }
        return text;
    }
}

