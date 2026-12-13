package com.aicourse.course.model;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程语料版本：知识库每次成功构建后的内容指纹。
 *
 * <p>用途：AI 答案落库时记录当时的语料版本，教材/章节/资源改动后仍能回答
 * “这条答案是哪一版语料生成的”。版本只由候选文档内容与名称决定，同一语料重复构建不变。</p>
 */
@Data
@TableName("course_corpus_versions")
public class CourseCorpusVersion {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 课程 ID；一门课一条当前版本记录 */
    private Long courseId;

    /** 内容指纹（SHA-256 前 16 位十六进制） */
    private String version;

    /** 构建时纳入的文档数 */
    private Integer docCount;

    /** 最近一次成功构建时间 */
    private LocalDateTime builtAt;
}
