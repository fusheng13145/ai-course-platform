#!/usr/bin/env python3
"""K-05 技术准备：从 tools/db/data/rag_corpus_4178_textbook.json 生成教材 9 章主表 DDL / 种子数据 / 校验 / 回滚脚本。
不执行任何数据库写入；仅生成可审阅的 SQL 文件。
输出目录：tools/db/k05-textbook/
"""
from __future__ import annotations

import hashlib
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
CORPUS = ROOT / "tools" / "db" / "data" / "rag_corpus_4178_textbook.json"
OUT = ROOT / "tools" / "db" / "k05-textbook"

PLATFORM_CHAPTER = {
    1: 7003001, 2: 7003002, 3: 7003003, 4: 7003004, 5: 7003006,
    6: 7003007, 7: 7003008, 8: 7003009, 9: 7003010,
}
COURSE_ID = 4178


def esc(s: str) -> str:
    return s.replace("\\", "\\\\").replace("'", "''")


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    data = json.loads(CORPUS.read_text(encoding="utf-8"))
    meta = data["meta"]
    docs = data["documents"]
    chapters_meta = meta["chapters"]
    assert len(docs) == 9 and len(chapters_meta) == 9, (len(docs), len(chapters_meta))
    text_sha = meta.get("textbook_docx_sha256", "")
    source_file = Path(meta.get("textbook_docx", "")).name or "计算机网络第八版谢希仁-第八版（1）.docx"

    ddl = f"""-- K-05：4178《计算机网络》教材 9 章主表（技术准备稿，待教师确认权威教材后由项目主执行）
-- 目标库：ai_course_platform（MySQL 8.4）；本脚本幂等（IF NOT EXISTS）。
-- 说明：主表独立于 course_chapters（平台教学章），通过 platform_chapter_id 建立映射，不改动既有业务表。

CREATE TABLE IF NOT EXISTS textbook_chapters (
    id BIGINT NOT NULL COMMENT '教材章ID = course_id*100 + 章号',
    course_id BIGINT NOT NULL COMMENT '课程ID',
    chapter_no INT NOT NULL COMMENT '教材章号 1-9',
    title VARCHAR(200) NOT NULL COMMENT '教材章标题',
    document_name VARCHAR(255) NOT NULL COMMENT 'RAG 语料文档名',
    content_chars INT NOT NULL COMMENT '清洗后正文字符数',
    raw_chars INT NULL COMMENT '清洗前字符数',
    exercises_trimmed TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否截断习题部分',
    platform_chapter_id BIGINT NULL COMMENT '映射的平台教学章 course_chapters.id',
    source_file VARCHAR(255) NOT NULL COMMENT '权威教材文件名',
    source_sha256 CHAR(64) NOT NULL COMMENT '教材 DOCX 的 SHA-256',
    content_sha256 CHAR(64) NOT NULL COMMENT '清洗后正文章节内容的 SHA-256',
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_textbook_chapter (course_id, chapter_no),
    KEY idx_textbook_platform (course_id, platform_chapter_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
  COMMENT='教材章节主表（K-05：4178 计算机网络第8版 9 章）';
"""
    (OUT / "01_create_textbook_main.sql").write_text(ddl, encoding="utf-8")

    rows = []
    for idx, (doc, cm) in enumerate(zip(docs, chapters_meta), start=1):
        content = doc["content"]
        content_sha = hashlib.sha256(content.encode("utf-8")).hexdigest()
        title = doc["document_name"].replace("计算机网络（第8版）", "").strip()
        rows.append(
            f"  ({COURSE_ID * 100 + idx}, {COURSE_ID}, {idx}, '{esc(title)}', "
            f"'{esc(doc['document_name'])}', {len(content)}, {cm.get('raw_chars', 'NULL')}, "
            f"{1 if cm.get('exercises_trimmed') else 0}, {PLATFORM_CHAPTER[idx]}, "
            f"'{esc(source_file)}', '{text_sha}', '{content_sha}')"
        )
    joined = ",\n".join(rows)
    seed = f"""-- K-05：教材 9 章主表种子数据（由 tools/db/k05-textbook/generate.py 从 rag_corpus_4178_textbook.json 生成）
-- 幂等：按主键/唯一键 ON DUPLICATE KEY UPDATE。执行前请先执行 01_create_textbook_main.sql。
-- 权威教材：{source_file}
-- 教材 DOCX SHA-256：{text_sha}
-- 语料生成时间：{meta.get('generated_at')}；清洗后总字符：{meta.get('clean_chars')}

INSERT INTO textbook_chapters
    (id, course_id, chapter_no, title, document_name, content_chars, raw_chars,
     exercises_trimmed, platform_chapter_id, source_file, source_sha256, content_sha256)
VALUES
{joined}
ON DUPLICATE KEY UPDATE
    title = VALUES(title),
    document_name = VALUES(document_name),
    content_chars = VALUES(content_chars),
    raw_chars = VALUES(raw_chars),
    exercises_trimmed = VALUES(exercises_trimmed),
    platform_chapter_id = VALUES(platform_chapter_id),
    source_file = VALUES(source_file),
    source_sha256 = VALUES(source_sha256),
    content_sha256 = VALUES(content_sha256);
"""
    (OUT / "02_seed_textbook_main.sql").write_text(seed, encoding="utf-8")

    verify = """-- K-05 试导入后校验（只读）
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
"""
    (OUT / "03_verify.sql").write_text(verify, encoding="utf-8")

    rollback = """-- K-05 回滚脚本（仅用于试导入环境；生产回滚需项目主书面授权）
-- 先备份：mysqldump --single-transaction ai_course_platform textbook_chapters > backup_before_rollback.sql
DROP TABLE IF EXISTS textbook_chapters;
-- 校验：SELECT COUNT(*) FROM information_schema.tables
--       WHERE table_schema = DATABASE() AND table_name = 'textbook_chapters';  -- 期望 0
"""
    (OUT / "rollback.sql").write_text(rollback, encoding="utf-8")

    print(f"OK k05 scripts: chapters={len(rows)} total_clean_chars={sum(len(d['content']) for d in docs)}")
    print("wrote", OUT.relative_to(ROOT))


if __name__ == "__main__":
    main()