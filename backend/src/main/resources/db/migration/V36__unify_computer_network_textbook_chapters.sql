-- V36: 将 4178《计算机网络》的章节口径统一为教材 9 章主纲。
--
-- 背景：知识点侧把教材第 7 章标成了“第 8 章”，而教材第 8、9 章又没有平台章承接；
-- 平台侧仍沿用原来的 8 个教学章，因此页面同时出现两个“第 8 章”。
-- 本迁移只处理 course_id=4178，不删除、不改写任何语义关系，只补一条第 4 章内部结构边，
-- 并把教材第 8、9 章的现有知识点子树挂接到对应平台章。
--
-- 幂等策略：固定业务 ID + ON DUPLICATE KEY UPDATE；重复执行只收敛章节标题和挂接关系。

-- 1. 知识点章节骨架：第 4 章合并网络层与路由，其余章按教材重新编号。
UPDATE knowledge_points
SET
    name = CASE id
        WHEN 7100003 THEN '第4章 网络层'
        WHEN 7100004 THEN '路由算法与协议'
        WHEN 7100005 THEN '第5章 运输层'
        WHEN 7100006 THEN '第6章 应用层'
        WHEN 7100007 THEN '第7章 网络安全'
        WHEN 7100008 THEN '第8章 互联网上的音频/视频服务'
        WHEN 7100009 THEN '第9章 无线网络和移动网络'
        ELSE name
    END,
    parent_id = CASE
        WHEN id = 7100004 THEN 7100003
        ELSE NULL
    END,
    order_index = CASE id
        WHEN 7100003 THEN 4
        WHEN 7100004 THEN 1
        WHEN 7100005 THEN 5
        WHEN 7100006 THEN 6
        WHEN 7100007 THEN 7
        WHEN 7100008 THEN 8
        WHEN 7100009 THEN 9
        ELSE order_index
    END,
    point_type = 'CHAPTER'
WHERE course_id = 4178
  AND id IN (7100003, 7100004, 7100005, 7100006, 7100007, 7100008, 7100009);

-- 前端章节树把 CONTAINS_CHAPTER 解释为“源属于目标”；补第 4 章内部结构，
-- 让路由算法与协议成为第 4 章下的可展开子层，而不是独立顶层章。
INSERT INTO knowledge_point_relations (
    source_id,
    target_id,
    relation_type,
    strength,
    description,
    created_at,
    is_quarantined
)
SELECT
    7100004,
    7100003,
    'CONTAINS_CHAPTER',
    1.00,
    '教材第4章内部结构：网络层包含路由算法与协议',
    CURRENT_TIMESTAMP,
    0
FROM knowledge_points source_point
JOIN knowledge_points target_point ON target_point.id = 7100003
WHERE source_point.id = 7100004
  AND source_point.course_id = 4178
  AND target_point.course_id = 4178
ON DUPLICATE KEY UPDATE
    strength = VALUES(strength),
    description = VALUES(description),
    is_quarantined = 0;

-- 2. 平台教学章：只改 4-8 章的标题/层级，新增第 8、9 章承接教材内容。
UPDATE course_chapters
SET
    title = CASE id
        WHEN 7003004 THEN '第4章 网络层'
        WHEN 7003005 THEN '路由算法与协议'
        WHEN 7003006 THEN '第5章 运输层'
        WHEN 7003007 THEN '第6章 应用层'
        WHEN 7003008 THEN '第7章 网络安全'
        ELSE title
    END,
    content = CASE id
        WHEN 7003004 THEN '网络层服务、IP 数据报、IPv4 编址、子网划分、ICMP 与路由算法。'
        WHEN 7003005 THEN '距离矢量、链路状态、BGP 与 SDN。'
        WHEN 7003006 THEN 'UDP 与 TCP：连接管理、流量控制与拥塞控制。'
        WHEN 7003007 THEN 'DNS、HTTP、邮件协议与 Socket 网络编程。'
        WHEN 7003008 THEN '密码学、TLS、防火墙与 VPN。'
        ELSE content
    END,
    parent_id = CASE
        WHEN id = 7003005 THEN 7003004
        ELSE NULL
    END,
    order_index = CASE id
        WHEN 7003004 THEN 4
        WHEN 7003005 THEN 1
        WHEN 7003006 THEN 5
        WHEN 7003007 THEN 6
        WHEN 7003008 THEN 7
        ELSE order_index
    END
WHERE course_id = 4178
  AND id IN (7003004, 7003005, 7003006, 7003007, 7003008);

INSERT INTO course_chapters (
    id,
    course_id,
    parent_id,
    title,
    content,
    order_index,
    duration,
    is_published,
    created_at
)
SELECT
    chapter_seed.id,
    4178,
    NULL,
    chapter_seed.title,
    chapter_seed.content,
    chapter_seed.order_index,
    320,
    1,
    CURRENT_TIMESTAMP
FROM courses course_row
JOIN (
    SELECT 7003009 AS id, '第8章 互联网上的音频/视频服务' AS title,
           '流式存储音频/视频、交互式音频/视频、实时流媒体与 RTP/RTCP。' AS content,
           8 AS order_index
    UNION ALL
    SELECT 7003010, '第9章 无线网络和移动网络',
           '无线局域网、802.11、移动 IP 与无线网络通信。',
           9
) chapter_seed
WHERE course_row.id = 4178
ON DUPLICATE KEY UPDATE
    course_id = VALUES(course_id),
    parent_id = VALUES(parent_id),
    title = VALUES(title),
    content = VALUES(content),
    order_index = VALUES(order_index),
    is_published = VALUES(is_published);

-- 3. 平台章挂接：递归收录教材第 8、9 章的章节/节/知识点子树。
-- ON DUPLICATE KEY UPDATE 保证重复执行不会产生重复挂接。
INSERT INTO chapter_knowledge_points (chapter_id, knowledge_point_id)
WITH RECURSIVE chapter_8_points AS (
    SELECT id
    FROM knowledge_points
    WHERE course_id = 4178 AND id = 7100008
    UNION ALL
    SELECT child.id
    FROM knowledge_points child
    JOIN chapter_8_points parent ON child.parent_id = parent.id
    WHERE child.course_id = 4178
)
SELECT 7003009, id
FROM chapter_8_points
ON DUPLICATE KEY UPDATE chapter_id = VALUES(chapter_id);

INSERT INTO chapter_knowledge_points (chapter_id, knowledge_point_id)
WITH RECURSIVE chapter_9_points AS (
    SELECT id
    FROM knowledge_points
    WHERE course_id = 4178 AND id = 7100009
    UNION ALL
    SELECT child.id
    FROM knowledge_points child
    JOIN chapter_9_points parent ON child.parent_id = parent.id
    WHERE child.course_id = 4178
)
SELECT 7003010, id
FROM chapter_9_points
ON DUPLICATE KEY UPDATE chapter_id = VALUES(chapter_id);
