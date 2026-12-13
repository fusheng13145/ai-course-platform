package com.aicourse.course.infrastructure;

import com.aicourse.course.model.ChapterItem;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * ChapterItem 数据访问 Mapper 接口（章节任务点）。
 * 继承 MyBatis-Plus {@code BaseMapper}，未定义额外自定义方法。
 */
@Mapper
public interface ChapterItemMapper extends BaseMapper<ChapterItem> {
}
