package com.aicourse.assessment.model;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 题目版本快照（L1-07）：对应数据表 question_versions（V67）。
 *
 * <p>每次题目写入（创建 / 修改 / 恢复）追加一条，{@code versionNo} 在同一题内从 1 递增；
 * {@code snapshot} 只含题目业务字段，不含 usage_count / correct_rate 等运行期读数。</p>
 */
@Data
@TableName("question_versions")
public class QuestionVersion {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long questionId;

    private Integer versionNo;

    private String snapshot;

    private Long createdBy;

    @TableField(fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
