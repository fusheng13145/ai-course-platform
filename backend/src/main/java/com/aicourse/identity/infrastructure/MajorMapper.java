package com.aicourse.identity.infrastructure;

import com.aicourse.identity.model.Major;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * Major 数据访问 Mapper 接口
 */
@Mapper
public interface MajorMapper extends BaseMapper<Major> {
}
