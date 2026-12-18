package com.aicourse.communication.infrastructure;

import com.aicourse.communication.model.NotificationUnreadState;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/** 通知未读计数 Mapper；增量更新走一条 upsert，避免读改写竞态。 */
@Mapper
public interface NotificationUnreadStateMapper extends BaseMapper<NotificationUnreadState> {

    @Insert("""
            INSERT INTO notification_unread_state (user_id, unread_count, last_notification_id, updated_at)
            VALUES (#{userId}, GREATEST(#{delta}, 0), GREATEST(#{lastId}, 0), NOW())
            ON DUPLICATE KEY UPDATE
                unread_count = GREATEST(unread_count + #{delta}, 0),
                last_notification_id = GREATEST(last_notification_id, #{lastId}),
                updated_at = NOW()
            """)
    int addDelta(@Param("userId") Long userId, @Param("delta") long delta, @Param("lastId") long lastId);

    /** 缺行时用现有数据初始化；已有行只推进 last_notification_id，不改计数避免覆盖并发增量。 */
    @Insert("""
            INSERT INTO notification_unread_state (user_id, unread_count, last_notification_id, updated_at)
            VALUES (#{userId}, GREATEST(#{unreadCount}, 0), GREATEST(#{lastId}, 0), NOW())
            ON DUPLICATE KEY UPDATE
                last_notification_id = GREATEST(last_notification_id, #{lastId}),
                updated_at = NOW()
            """)
    int initIfAbsent(@Param("userId") Long userId, @Param("unreadCount") long unreadCount,
                     @Param("lastId") long lastId);

    /**
     * 对账修复：仅当缓存值仍等于读取时的旧值才覆盖，避免并发增减被旧快照回写覆盖。
     */
    @Update("""
            UPDATE notification_unread_state
            SET unread_count = GREATEST(#{unreadCount}, 0),
                last_notification_id = GREATEST(last_notification_id,
                    COALESCE((SELECT MAX(id) FROM notifications WHERE user_id = #{userId}), 0)),
                updated_at = NOW()
            WHERE user_id = #{userId}
              AND COALESCE(unread_count, 0) = #{expectedUnread}
            """)
    int repairUnread(@Param("userId") Long userId, @Param("expectedUnread") long expectedUnread,
                     @Param("unreadCount") long unreadCount);

    @Update("""
            UPDATE notification_unread_state
            SET unread_count = 0,
                last_notification_id = GREATEST(last_notification_id,
                    COALESCE((SELECT MAX(id) FROM notifications WHERE user_id = #{userId}), 0)),
                updated_at = NOW()
            WHERE user_id = #{userId}
            """)
    int resetUnread(@Param("userId") Long userId);
}
