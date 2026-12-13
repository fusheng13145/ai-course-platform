package com.aicourse.assessment.infrastructure;

import com.aicourse.assessment.model.Question;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * Question 数据访问 Mapper 接口
 * 继承自 MyBatis-Plus 的 {@code BaseMapper}，提供该实体的基础 CRUD 操作。
 */
@Mapper
public interface QuestionMapper extends BaseMapper<Question> {

    /**
     * 原子记一次作答：使用次数 +1，正确率按「历史正确数 + 本次」重算。
     *
     * <p><b>为什么是一条 SQL</b>：作答统计是高频写（一次测验/考试 = 全班每题各一次），
     * 先 {@code selectById} 再 {@code updateById} 的读改写会丢更新；这里把读与写放进同一条
     * UPDATE，由数据库保证原子性。</p>
     *
     * <p><b>赋值顺序不能换</b>：MySQL 单表 UPDATE 的 SET 子句从左到右求值，后面的列能看到
     * 前面列的新值。{@code correct_rate} 必须写在 {@code usage_count} 之前，才能用旧的使用次数
     * 算新正确率；顺序颠倒会让分母提前 +1，正确率被系统性低估。</p>
     *
     * <p>历史正确数由 {@code correct_rate * usage_count} 反推，与既有统计口径一致。</p>
     *
     * @param questionId 题目ID
     * @param correct    本次是否答对（1 对 / 0 错）
     * @return 受影响行数；0 表示题目不存在
     */
    @Update("""
            UPDATE questions
               SET correct_rate = LEAST(1, ROUND(
                       (COALESCE(correct_rate, 0) * COALESCE(usage_count, 0) + #{correct})
                       / (COALESCE(usage_count, 0) + 1), 4)),
                   usage_count = COALESCE(usage_count, 0) + 1,
                   updated_at = NOW()
             WHERE id = #{questionId}
            """)
    int recordAnswer(@Param("questionId") Long questionId, @Param("correct") int correct);
}
