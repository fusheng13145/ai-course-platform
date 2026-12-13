package com.aicourse.storage.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

/**
 * 单资源访问统计（L1-12）。
 *
 * <p>口径：同一人、同一资源、同一天、同一动作只计 1 次；计数来自
 * {@code resource_access_logs} 查询时去重，不新增归档表。</p>
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ResourceAccessStatsVO {

    private Long resourceId;

    private String fileName;

    /** 统计起始日（含） */
    private LocalDate from;

    /** 统计结束日（含） */
    private LocalDate to;

    /** 去重后的预览次数（人/资源/天） */
    private Long viewCount;

    /** 去重后的下载次数（人/资源/天） */
    private Long downloadCount;

    /** 区间内预览过的去重人数 */
    private Long viewerCount;

    /** 区间内下载过的去重人数 */
    private Long downloaderCount;

    /** 按日明细，区间内无访问的日期补 0 */
    private List<DailyAccess> daily;

    @Data
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class DailyAccess {
        private LocalDate date;
        private Long viewCount;
        private Long downloadCount;

        public DailyAccess() {
        }

        public DailyAccess(LocalDate date, Long viewCount, Long downloadCount) {
            this.date = date;
            this.viewCount = viewCount;
            this.downloadCount = downloadCount;
        }
    }
}
