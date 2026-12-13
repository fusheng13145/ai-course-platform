package com.aicourse.learning.infrastructure;

import com.aicourse.learning.model.ChapterQuizAttempt;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * ChapterQuizAttempt 数据访问 Mapper 接口（章节测验作答）。
 * 继承 MyBatis-Plus {@code BaseMapper}，未定义额外自定义方法。
 */
@Mapper
public interface ChapterQuizAttemptMapper extends BaseMapper<ChapterQuizAttempt> {
}
