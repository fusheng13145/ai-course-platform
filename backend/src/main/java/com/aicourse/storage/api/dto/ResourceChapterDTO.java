package com.aicourse.storage.api.dto;

import lombok.Data;

/**
 * 资源归属章节调整入参。chapterId 为空表示解除章节归属（回到课程级资料）。
 */
@Data
public class ResourceChapterDTO {

    private Long chapterId;
}
