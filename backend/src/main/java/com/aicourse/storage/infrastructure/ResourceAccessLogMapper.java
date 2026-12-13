package com.aicourse.storage.infrastructure;

import com.aicourse.storage.model.ResourceAccessLog;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 资料访问日志 Mapper（仅追加与按课程聚合读取）。
 */
@Mapper
public interface ResourceAccessLogMapper extends BaseMapper<ResourceAccessLog> {
}
