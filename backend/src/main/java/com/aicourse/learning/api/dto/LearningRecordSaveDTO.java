package com.aicourse.learning.api.dto;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.learning.model.LearningRecord;
import com.aicourse.shared.web.exception.BusinessException;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Set;

/**
 * 学习记录上报入参（入参收实体加固）。
 *
 * <p><b>为什么不直接绑 {@code LearningRecord} 实体</b>：实体直绑时客户端可以自带 {@code userId}
 * （把学时记到别人账上＝跨人写越权）、{@code id}／{@code createdAt}。DTO 只暴露行为字段，
 * 归属用户由控制器取登录身份写入。</p>
 *
 * <p><b>V47（2026-12-05）：完成语义退役</b>。学习完成态统一到章节任务点进度表
 * {@code chapter_item_progress}，本表不再承担「完成」语义：{@code actionType} 白名单去掉
 * {@code complete}，只保留 {@code view}（查看）与 {@code download}（下载）。
 * 存量 {@code action_type='complete'} 的记录<b>不删除</b>，作为只读历史保留
 * （其完成含义已由 V47 迁移搬进 {@code chapter_item_progress}）。</p>
 */
@Schema(name = "LearningRecordSaveDTO", description = "学习记录上报入参；userId/主键/创建时间不接受客户端传入")
@Data
public class LearningRecordSaveDTO {

    /** 允许上报的行为类型（大小写不敏感）。完成语义已退役，complete 不在其中。 */
    private static final Set<String> ALLOWED_ACTION_TYPES = Set.of("view", "download");

    /** 已退役的行为类型：单独给一条明确错误，而不是笼统的「取值不合法」。 */
    private static final String RETIRED_ACTION_TYPE = "complete";

    @Schema(description = "资源ID", example = "101")
    private Long resourceId;

    @Schema(description = "章节ID", example = "202")
    private Long chapterId;

    @Schema(description = "课程ID", example = "4007")
    private Long courseId;

    @Schema(description = "行为类型：view-查看，download-下载（complete 已退役，不再受理）", example = "VIEW")
    private String actionType;

    @Schema(description = "本次时长（秒）", example = "600")
    private Integer duration;

    @Schema(description = "进度百分比", example = "45.5")
    private BigDecimal progress;

    @Schema(description = "扩展元数据（JSON 文本）")
    private String metadata;

    /** 单次上报时长上限（秒）：12 小时。超过即视为异常数据，不进学习时长统计。 */
    static final int MAX_REPORT_DURATION_SECONDS = 12 * 3600;

    public LearningRecord toEntity() {
        LearningRecord record = new LearningRecord();
        applyTo(record);
        return record;
    }

    public void applyTo(LearningRecord record) {
        validateActionType();
        validateDuration();
        record.setResourceId(resourceId);
        record.setChapterId(chapterId);
        record.setCourseId(courseId);
        record.setActionType(actionType);
        record.setDuration(duration);
        record.setProgress(progress);
        record.setMetadata(metadata);
    }

    /**
     * 时长校验：学习时长直接进入学生「学习时长」统计与趋势图，客户端可任意填数就会把读数污染成假的。
     *
     * <p>只做边界约束（非负、单次不超过 {@link #MAX_REPORT_DURATION_SECONDS}）；真正的防刷时长
     * 依赖任务点上报的服务端校验（视频反拖拽、停留受真实时间约束），本通道只收行为时长，
     * 不接受「一次上报一天」这类明显不可能的读数。</p>
     */
    private void validateDuration() {
        if (duration == null) {
            return;
        }
        if (duration < 0) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "duration 不能为负数");
        }
        if (duration > MAX_REPORT_DURATION_SECONDS) {
            throw new BusinessException(ApiCode.BAD_REQUEST,
                    "duration 超过单次上报上限（" + MAX_REPORT_DURATION_SECONDS + " 秒）");
        }
    }

    /**
     * 行为类型白名单校验：只接受 {@code view} / {@code download}。
     *
     * <p>{@code complete} 单独报错并说明去向——完成态已统一到 {@code chapter_item_progress}，
     * 学习记录不再承载完成语义。</p>
     */
    private void validateActionType() {
        String value = actionType == null ? "" : actionType.trim().toLowerCase(Locale.ROOT);
        if (RETIRED_ACTION_TYPE.equals(value)) {
            throw new BusinessException(ApiCode.BAD_REQUEST,
                    "不支持 complete：完成语义已统一到章节任务点进度（chapter_item_progress），"
                            + "学习记录只接受 view / download");
        }
        if (!ALLOWED_ACTION_TYPES.contains(value)) {
            throw new BusinessException(ApiCode.BAD_REQUEST,
                    "actionType 不合法（只接受 view / download）");
        }
    }
}
