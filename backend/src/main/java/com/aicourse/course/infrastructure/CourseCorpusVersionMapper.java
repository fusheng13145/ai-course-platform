package com.aicourse.course.infrastructure;

import com.aicourse.course.model.CourseCorpusVersion;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 课程语料版本表 Mapper。 */
@Mapper
public interface CourseCorpusVersionMapper extends BaseMapper<CourseCorpusVersion> {
}
