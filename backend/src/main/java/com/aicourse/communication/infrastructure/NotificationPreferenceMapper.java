package com.aicourse.communication.infrastructure;

import com.aicourse.communication.model.NotificationPreference;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 通知免打扰偏好 Mapper。 */
@Mapper
public interface NotificationPreferenceMapper extends BaseMapper<NotificationPreference> {
}
