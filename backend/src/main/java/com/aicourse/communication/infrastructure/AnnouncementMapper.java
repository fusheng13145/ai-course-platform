package com.aicourse.communication.infrastructure;

import com.aicourse.communication.model.Announcement;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 公告 Mapper（WP8，V16）。
 */
@Mapper
public interface AnnouncementMapper extends BaseMapper<Announcement> {
}
