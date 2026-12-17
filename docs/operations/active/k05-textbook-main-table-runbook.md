# K-05 教材 9 章主表接入 Runbook（技术准备完成 · 待教师确认后执行生产）

> 课程 4178《计算机网络》（谢希仁 第 8 版）｜整理时间：2026-12-17
> 状态：**技术准备 + 临时库演练 + 生产执行均已完成（2026-12-17）**：生产库已执行 00 标题对齐 / 01 建表 / 02 种子 / 03 校验（连续两次导入幂等）/ 04 图谱结构对齐 / 05 遗留小节下线。**开发与内部验收不以教师签收为前置条件**；签收表仅作可选记录。
> **权威原则（2026-12-17）**：一切与知识点相关的名称、描述、章节归属一律以教材《计算机网络》（谢希仁，第 8 版）为准；平台章名、章节点名/描述与教材不一致处按教材对齐，不再保留“平台自定名”。
> 生产执行证据见 `docs/operations/active/k05-structure-alignment-20261217.md`。

## 1. 权威教材确认

| 项 | 值 |
| --- | --- |
| 权威 DOCX | `..\DeepSeek-RAG-Chatbot-main\data\documents\计算机网络第八版谢希仁-第八版（1）.docx` |
| 大小 / SHA-256 | 1,514,246 字节 / `3c2d3a54f13e0534de99798da9f669e34b0db028749fbf2226e413becd01a90e` |
| 同源章节 JSON | `graph_data/…docx_chapters.json`，SHA-256 `7551b6f0…` |
| RAG 语料 | `tools/db/data/rag_corpus_4178_textbook.json`：9 章、清洗后 514,073 字、9 章均截断习题 |
| 一致性 | 语料 `meta.textbook_docx_sha256` 与当前 DOCX 实测 SHA-256 一致 |

> 说明：教材版本按仓库协同约定执行（DOCX SHA-256 已核对一致）；教师签收表非开发阻塞项，仅作可选留档。

## 2. 交付脚本（`tools/db/k05-textbook/`）

| 文件 | 作用 | 是否已演练 |
| --- | --- | --- |
| `generate.py` | 从语料 JSON 生成以下 SQL | 已跑（9 章 / 514,073 字） |
| `00_align_textbook_titles.sql` | 按教材对齐：平台章 7003001/7003003 标题、7003005 专题章正名为“4.6 互联网的路由选择协议”、9 个章节点名称/描述清除旧平台编号 | 已演练 |
| `01_create_textbook_main.sql` | 建 `textbook_chapters` 主表（幂等 `IF NOT EXISTS`） | 已演练 |
| `02_seed_textbook_main.sql` | 写入 9 章（按主键/唯一键 `ON DUPLICATE KEY UPDATE` 幂等） | 已演练（连续执行 2 次） |
| `03_verify.sql` | 行数/章号范围/总字数/平台章映射校验 | 已演练 |
| `rollback.sql` | `DROP TABLE IF EXISTS textbook_chapters`（仅试导入环境；生产需授权） | 已演练 |

主表字段：`id`（=course_id×100+章号，417801–417809）、`course_id`、`chapter_no`、`title`、`document_name`、`content_chars`、`raw_chars`、`exercises_trimmed`、`platform_chapter_id`、`source_file`、`source_sha256`、`content_sha256`、时间戳。**不改动任何既有业务表**。

## 3. 临时库演练记录（2026-12-17）

### 3.0 教材对齐演练（`00_align_textbook_titles.sql`）
- 对齐前：平台章与教材标题 2 处不一致（1 第1章 网络概述与体系结构 vs 第1章 概述；3 第3章 数据链路层与以太网 vs 第3章 数据链路层）。
- 连续执行 00 两次（幂等）后：标题不一致 0 行；`03_verify.sql` 的章节点标题一致性检查返回 0 行；7003001=第1章 概述、7003003=第3章 数据链路层、7003005=4.6 互联网的路由选择协议；章节点 7100000–7100009 描述统一为“教材章节：第 N 章 …”。
- 日志：`logs/k05-rehearsal/rehearsal-20261217-align.txt`。
- “图谱重算”与遗留结构已于 2026-12-17 在生产库处理：`04_align_graph_textbook.sql` 将第 4 章 4.6–4.10 改为直属 7100003 并移除非教材模块 7100004（知识图谱 563 点 / 2094 关系 / 384 挂接，Neo4j 同步 563/2094）；`05_retire_legacy_subchapters.sql` 已归档并下线平台自建小节 7203001–7203020（20 章，0 知识点挂接）。详见 `k05-structure-alignment-20261217.md`；`tools/course/fixtures/knowledge-graph/computer-network-4178` 旧快照已归档保存，不再代表生产库。

- 环境：本机 MySQL 8.4.6，临时库 `aicourse_k05_rehearsal`（演练后已整库 DROP，未触碰 `ai_course_platform`）。
- 步骤与读数：
  1. 建表成功；从真实库只读复制 4178 的 `course_chapters` 9 行作映射夹具。
  2. 种子连续执行 2 次（在 00 对齐后的夹具上）→ `row_count=9, min_no=1, max_no=9, total_clean_chars=514073, null_platform_map=0`（幂等通过）。
  3. 9 章全部命中平台章标题且与教材标题逐字一致（由 00 对齐脚本保证，见 §3.0）。
  4. `mysqldump --single-transaction` 备份成功（6,145 字节）。
  5. 执行 `rollback.sql` 后表数=0；再用备份恢复后 `COUNT(*)=9, MIN=1, MAX=9`，证明备份可回滚。
- 原始日志：`logs/k05-rehearsal/rehearsal-20261217.txt`（构建产物目录，不入库）。

## 4. 生产接入步骤（2026-12-17 已全部执行）

1. 权威教材：DOCX SHA-256 已核对一致；平台章名已按教材对齐（不依赖教师签收）。
2. 备份：`data/backups/pre_textbook_align_20261217.sql`（00/04/05 前，19,915,705 字节）与 `data/backups/pre_textbook_main_20261217.sql`（01/02/03 前，19,894,747 字节）。
3. **已执行（2026-12-17）**：`00_align_textbook_titles.sql` → `04_align_graph_textbook.sql` → `05_retire_legacy_subchapters.sql`；随后 `01_create_textbook_main.sql` → `02_seed_textbook_main.sql`（连续两次幂等）→ `03_verify.sql`：9 行 / 章号 1–9 / 514,073 字 / 映射 0 空 / 平台章标题与教材逐字一致 / 章节点标题一致。证据 `k05-structure-alignment-20261217.md`。
4. 回滚：确认异常时停应用写入 → 执行 `rollback.sql`（教材主表）或从步骤 2 整库备份恢复；遗留小节可用 `data/backups/archive/legacy-subchapters-7203001-7203020-20261217.sql` 恢复。

## 5. 验收与留档

签收表：`tools/evaluation/k05-textbook-teacher-signoff.csv`（9 章 + 教材版本 + 标题映射；签收栏留空不阻塞开发与内部验收）。
**2026-12-17 生产执行与校验通过，K-05 技术接入已完成；教师签收仅作可选留档。**