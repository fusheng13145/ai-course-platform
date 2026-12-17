-- 图谱结构按教材《计算机网络》（谢希仁 第 8 版）对齐（仅 course_id=4178，幂等可重跑）
-- 背景：平台旧把 4.6–4.10 挂在非教材模块节点 7100004“路由算法与协议”下；
--       教材第 4 章直属小节为 4.1–4.10，4.6–4.10 应直接归属章节点 7100003（第4章 网络层）。
-- 处理：1) 4.6–4.10 五个小节节点改挂 7100003；2) 相关 CONTAINS_CHAPTER 改为指向 7100003；
--       3) 原挂在 7100004 下的归属关系改挂教材小节；4) 删除非教材模块节点 7100004 及其挂接。
-- 执行前请先整库备份（data/backups/pre_textbook_align_20261217.sql 或更新备份）。

START TRANSACTION;

-- 1. 第 4 章：4.6–4.10 小节回归章节点 7100003 直属
UPDATE knowledge_points
   SET parent_id = 7100003
 WHERE course_id = 4178
   AND id IN (7100087, 7100100, 7100106, 7100113, 7100121)
   AND parent_id = 7100004;

-- 2. 章节包含关系：上述 5 个小节的 CONTAINS_CHAPTER 由 7100004 改为 7100003
UPDATE knowledge_point_relations
   SET target_id = 7100003
 WHERE relation_type = 'CONTAINS_CHAPTER'
   AND source_id IN (7100087, 7100100, 7100106, 7100113, 7100121)
   AND target_id = 7100004;

-- 3. 原归属 7100004 的知识点改挂教材对应小节
--    路由/路由协议类 → 4.6 互联网的路由选择协议；SDN → 4.10 软件定义网络SDN简介
UPDATE knowledge_point_relations
   SET target_id = 7100087
 WHERE relation_type = 'BELONGS_TO'
   AND target_id = 7100004
   AND source_id IN (20053, 7000025, 7000026, 7000027, 7000028);

UPDATE knowledge_point_relations
   SET target_id = 7100121
 WHERE relation_type = 'BELONGS_TO'
   AND target_id = 7100004
   AND source_id = 7000029;

-- 4. 清理非教材模块节点 7100004 的直接挂接与残留关系
DELETE FROM chapter_knowledge_points
 WHERE chapter_id = 7003005
   AND knowledge_point_id = 7100004;

DELETE FROM knowledge_point_relations
 WHERE source_id = 7100004 OR target_id = 7100004;

DELETE FROM knowledge_points
 WHERE course_id = 4178
   AND id = 7100004;

COMMIT;

-- 验收（应返回 0 行）：
-- 1) 第 4 章下仍存在非教材子节点或 4.6–4.10 未直属：
-- SELECT id, parent_id, name FROM knowledge_points
--  WHERE course_id=4178 AND id IN (7100087,7100100,7100106,7100113,7100121) AND parent_id<>7100003;
-- SELECT COUNT(*) AS legacy_module_left FROM knowledge_points WHERE course_id=4178 AND id=7100004;
-- 2) 第 4 章直属子节点应恰为 4.1–4.10 十个（无 7100004）：
-- SELECT COUNT(*) AS ch4_direct_children FROM knowledge_points WHERE course_id=4178 AND parent_id=7100003 AND point_type='CHAPTER';