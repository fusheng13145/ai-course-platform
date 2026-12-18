package com.aicourse.ai.model;

import java.util.List;

/** 分层提示响应（X-05）：level 1=思路 2=关键步骤 3=完整解析。 */
public record NetworkHintVO(
        int level,
        String levelLabel,
        String hint,
        List<QaSourceVO> sources) {
}