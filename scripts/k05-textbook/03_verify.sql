-- K-05 试导入后校验（只读）
SELECT COUNT(*) AS row_count,
       MIN(chapter_no) AS min_no,
       MAX(chapter_no) AS max_no,
       SUM(content_chars) AS total_clean_chars,
       SUM(platform_chapter_id IS NULL) AS null_platform_map
FROM textbook_chapters
WHERE course_id = 4178;

-- 期望：row_count=9, min_no=1, max_no=9, total_clean_chars=514073, null_platform_map=0
SELECT t.chapter_no, t.title, t.platform_chapter_id, c.title AS platform_title, t.content_chars
FROM textbook_chapters t
LEFT JOIN course_chapters c ON c.id = t.platform_chapter_id
WHERE t.course_id = 4178
ORDER BY t.chapter_no;
-- 期望：9 行全部命中 platform_title（无 NULL）

-- 幂等复验：再次执行 02_seed_textbook_main.sql 后 row_count 仍为 9
