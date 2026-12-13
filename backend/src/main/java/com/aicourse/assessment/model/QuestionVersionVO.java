package com.aicourse.assessment.model;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 题目的一个历史版本（L1-07）：列表只回可读摘要，还原走版本号、由服务端取整份快照。
 */
public record QuestionVersionVO(int versionNo,
                                LocalDateTime createdAt,
                                Long createdBy,
                                String content,
                                String type,
                                BigDecimal score,
                                String difficulty,
                                boolean latest) {
}
