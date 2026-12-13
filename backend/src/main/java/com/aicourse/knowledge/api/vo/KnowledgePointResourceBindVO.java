package com.aicourse.knowledge.api.vo;

import lombok.Data;

/** 知识点资源绑定结果。 */
@Data
public class KnowledgePointResourceBindVO {

    /** 本次新绑定数量 */
    private int bound;

    /** 已存在或重复勾选而跳过的数量 */
    private int skipped;
}
