-- V84 未读计数对账：修复历史批量通知/直接写入绕过增量维护造成的未读数漂移
INSERT INTO notification_unread_state (user_id, unread_count, last_notification_id, updated_at)
SELECT n.user_id, SUM(CASE WHEN n.is_read = 0 THEN 1 ELSE 0 END), COALESCE(MAX(n.id), 0), NOW()
FROM notifications n
LEFT JOIN notification_unread_state s ON s.user_id = n.user_id
WHERE s.user_id IS NULL
GROUP BY n.user_id;

UPDATE notification_unread_state s
LEFT JOIN (
    SELECT user_id, SUM(CASE WHEN is_read = 0 THEN 1 ELSE 0 END) AS unread_count, COALESCE(MAX(id), 0) AS last_id
    FROM notifications
    GROUP BY user_id
) t ON t.user_id = s.user_id
SET s.unread_count = COALESCE(t.unread_count, 0),
    s.last_notification_id = GREATEST(s.last_notification_id, COALESCE(t.last_id, 0)),
    s.updated_at = NOW();