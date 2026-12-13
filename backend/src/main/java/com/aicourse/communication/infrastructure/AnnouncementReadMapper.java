package com.aicourse.communication.infrastructure;

import com.aicourse.communication.model.AnnouncementRead;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 公告独立已读 Mapper（阶段 2-⑥）。 */
@Mapper
public interface AnnouncementReadMapper extends BaseMapper<AnnouncementRead> {
}
