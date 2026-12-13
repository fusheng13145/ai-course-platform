package com.aicourse.course.infrastructure;

import com.aicourse.course.model.ChapterAnnotation;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * ChapterAnnotation 数据访问 Mapper 接口（章节图文标注）。
 * 继承 MyBatis-Plus {@code BaseMapper}，未定义额外自定义方法。
 */
@Mapper
public interface ChapterAnnotationMapper extends BaseMapper<ChapterAnnotation> {
}
