package com.aicourse.communication.infrastructure;

import com.aicourse.communication.model.NotificationEventOutbox;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 通知事件 outbox Mapper。 */
@Mapper
public interface NotificationEventOutboxMapper extends BaseMapper<NotificationEventOutbox> {
}
