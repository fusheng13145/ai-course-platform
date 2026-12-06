-- V48: 4178《计算机网络》ARP 单知识点学习闭环的数据底座。
--
-- 本迁移只处理 course_id=4178：
--   1. 补齐三道 ARP 专项练习题，固定题号，支持重复执行；
--   2. 建立 4.2.3 IP 地址与 MAC 地址 → 4.2.4 ARP 的先修关系；
--   3. 将 ARP 知识点挂接到平台第 4 章；
--   4. 在知识点描述中记录权威教材文件名与证据行号。
--
-- 固定题号已被其他课程占用时，INSERT 不插入，后续 UPDATE 也因 course_id 条件不匹配而跳过，
-- 不会覆盖其他课程题目。脚本只做新增或按课程范围更新，不执行删除类操作。

-- 1. ARP 专项练习：同一局域网内 IP→MAC、请求携带发送方映射、缓存减少广播。
INSERT INTO questions (
    id,
    type,
    content,
    options,
    correct_answers,
    difficulty,
    score,
    knowledge_points,
    explanation,
    usage_count,
    course_id,
    created_by,
    is_active
)
SELECT
    47180001,
    'SINGLE_CHOICE',
    'ARP 协议在同一局域网内的主要作用是什么？',
    JSON_ARRAY(
        '把 IP 地址解析为 MAC 地址',
        '把域名解析为 IP 地址',
        '为跨网络数据报选择下一跳路由器',
        '为应用进程分配端口号'
    ),
    JSON_ARRAY('A'),
    'EASY',
    5.00,
    JSON_ARRAY('4.2.4 地址解析协议ARP'),
    'ARP 用于解决同一局域网内“已知 IP 地址找 MAC 地址”的问题，结果写入 MAC 帧。',
    0,
    4178,
    NULL,
    1
FROM courses course_row
WHERE course_row.id = 4178
  AND NOT EXISTS (
      SELECT 1 FROM questions existing WHERE existing.id = 47180001
  );

UPDATE questions
SET
    type = 'SINGLE_CHOICE',
    content = 'ARP 协议在同一局域网内的主要作用是什么？',
    options = JSON_ARRAY(
        '把 IP 地址解析为 MAC 地址',
        '把域名解析为 IP 地址',
        '为跨网络数据报选择下一跳路由器',
        '为应用进程分配端口号'
    ),
    correct_answers = JSON_ARRAY('A'),
    difficulty = 'EASY',
    score = 5.00,
    knowledge_points = JSON_ARRAY('4.2.4 地址解析协议ARP'),
    explanation = 'ARP 用于解决同一局域网内“已知 IP 地址找 MAC 地址”的问题，结果写入 MAC 帧。',
    course_id = 4178,
    created_by = NULL,
    is_active = 1
WHERE id = 47180001
  AND course_id = 4178;

INSERT INTO questions (
    id,
    type,
    content,
    options,
    correct_answers,
    difficulty,
    score,
    knowledge_points,
    explanation,
    usage_count,
    course_id,
    created_by,
    is_active
)
SELECT
    47180002,
    'SINGLE_CHOICE',
    '发送方在 ARP 请求中会携带哪项信息？',
    JSON_ARRAY(
        '只携带发送方的 IP 地址',
        '发送方自己的 IP 地址到 MAC 地址映射',
        '目标主机的完整路由表',
        '目标应用进程的端口号'
    ),
    JSON_ARRAY('B'),
    'MEDIUM',
    5.00,
    JSON_ARRAY('4.2.4 地址解析协议ARP'),
    'ARP 请求同时让接收方获知请求方的 IP→MAC 映射，便于对方直接回复。',
    0,
    4178,
    NULL,
    1
FROM courses course_row
WHERE course_row.id = 4178
  AND NOT EXISTS (
      SELECT 1 FROM questions existing WHERE existing.id = 47180002
  );

UPDATE questions
SET
    type = 'SINGLE_CHOICE',
    content = '发送方在 ARP 请求中会携带哪项信息？',
    options = JSON_ARRAY(
        '只携带发送方的 IP 地址',
        '发送方自己的 IP 地址到 MAC 地址映射',
        '目标主机的完整路由表',
        '目标应用进程的端口号'
    ),
    correct_answers = JSON_ARRAY('B'),
    difficulty = 'MEDIUM',
    score = 5.00,
    knowledge_points = JSON_ARRAY('4.2.4 地址解析协议ARP'),
    explanation = 'ARP 请求同时让接收方获知请求方的 IP→MAC 映射，便于对方直接回复。',
    course_id = 4178,
    created_by = NULL,
    is_active = 1
WHERE id = 47180002
  AND course_id = 4178;

INSERT INTO questions (
    id,
    type,
    content,
    options,
    correct_answers,
    difficulty,
    score,
    knowledge_points,
    explanation,
    usage_count,
    course_id,
    created_by,
    is_active
)
SELECT
    47180003,
    'SINGLE_CHOICE',
    'ARP 高速缓存的主要作用是什么，映射通常保留多久？',
    JSON_ARRAY(
        '减少重复广播，映射通常保留约 10～20 分钟',
        '增加广播频率，映射只在一次请求内有效',
        '永久保存映射，直到主机重启',
        '只缓存目标端口号，与 IP/MAC 映射无关'
    ),
    JSON_ARRAY('A'),
    'MEDIUM',
    5.00,
    JSON_ARRAY('4.2.4 地址解析协议ARP'),
    'ARP 高速缓存减少重复广播、提高效率；教材指出映射项的生存时间通常为 10～20 分钟。',
    0,
    4178,
    NULL,
    1
FROM courses course_row
WHERE course_row.id = 4178
  AND NOT EXISTS (
      SELECT 1 FROM questions existing WHERE existing.id = 47180003
  );

UPDATE questions
SET
    type = 'SINGLE_CHOICE',
    content = 'ARP 高速缓存的主要作用是什么，映射通常保留多久？',
    options = JSON_ARRAY(
        '减少重复广播，映射通常保留约 10～20 分钟',
        '增加广播频率，映射只在一次请求内有效',
        '永久保存映射，直到主机重启',
        '只缓存目标端口号，与 IP/MAC 映射无关'
    ),
    correct_answers = JSON_ARRAY('A'),
    difficulty = 'MEDIUM',
    score = 5.00,
    knowledge_points = JSON_ARRAY('4.2.4 地址解析协议ARP'),
    explanation = 'ARP 高速缓存减少重复广播、提高效率；教材指出映射项的生存时间通常为 10～20 分钟。',
    course_id = 4178,
    created_by = NULL,
    is_active = 1
WHERE id = 47180003
  AND course_id = 4178;

-- 2. 先修关系方向固定为 source → target，并排除隔离边。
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
    prerequisite.id,
    arp.id,
    'PREREQUISITE',
    1.00,
    '学习 ARP 前应先理解 IP 地址与 MAC 地址的对应关系',
    CURRENT_TIMESTAMP,
    0
FROM knowledge_points prerequisite
JOIN knowledge_points arp ON arp.id = 7100045
WHERE prerequisite.id = 7100042
  AND prerequisite.course_id = 4178
  AND arp.course_id = 4178
ON DUPLICATE KEY UPDATE
    strength = VALUES(strength),
    description = VALUES(description),
    is_quarantined = 0;

-- 3. ARP 节点显式挂接到平台第 4 章，学习上下文不再依赖标题兜底。
INSERT INTO chapter_knowledge_points (chapter_id, knowledge_point_id)
SELECT platform_chapter.id, arp.id
FROM course_chapters platform_chapter
JOIN knowledge_points arp ON arp.id = 7100045
WHERE platform_chapter.id = 7003004
  AND platform_chapter.course_id = 4178
  AND arp.course_id = 4178
ON DUPLICATE KEY UPDATE chapter_id = VALUES(chapter_id);

-- 4. 教材证据只记录位置和结论，不把 DOCX 正文复制进业务表。
UPDATE knowledge_points
SET description = CONCAT(
    '教材：计算机网络第八版谢希仁-第八版（1）.docx；',
    '证据行 8748、8853、8855、8857、8867、8871、13141。',
    'ARP 在同一局域网内把 IP 地址解析为 MAC 地址，请求携带发送方映射，',
    '高速缓存通过复用映射减少广播，映射通常保留约 10～20 分钟。'
)
WHERE id = 7100045
  AND course_id = 4178;
