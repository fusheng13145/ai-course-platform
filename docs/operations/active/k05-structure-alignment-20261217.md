# 4178 教材结构对齐与遗留小节下线（2026-12-17）

> 课程 4178《计算机网络》｜权威：教材《计算机网络》（谢希仁 第 8 版），DOCX SHA-256 `3c2d3a54…`
> 结论：生产库完成教材标题对齐、图谱层级对齐、遗留自建小节下线；Neo4j 运行态已按 MySQL 全量快照重同步。演示服务全栈在线。

## 1. 备份与归档

| 项 | 位置 | 说明 |
| --- | --- | --- |
| 生产库整库备份 | `data/backups/pre_textbook_align_20261217.sql`（00/04/05 前）；`data/backups/pre_textbook_main_20261217.sql`（01/02/03 前，19,894,747 字节） | `mysqldump --single-transaction --routines --triggers` |
| demo-data 旧快照归档 | `data/backups/archive/demo-data-computer-network-4178-20261217.zip` | 116,550 字节；SHA-256 `da0a7d91d2a8d68b549be2f0f28890535d18759b4cda75395d0965f1855272db`；原目录保留为只读历史夹具（测试仍按旧快照计数，不再作生产依据） |
| 7100004 变更前快照 | `data/backups/archive/graph-7100004-before-20261217.json` | 旧模块节点 + 12 条关系 + 1 条章节挂接 |
| 遗留小节归档 | `data/backups/archive/legacy-subchapters-7203001-7203020-20261217.sql` | 21,655 字节，含可恢复 INSERT：20 章节 / 22 内容项 / 7 讨论主题 / 21 帖子 / 3 点赞 / 2 举报 |

> `data/backups/` 为忽略目录，归档文件不进入版本库。

## 2. 生产库与图谱对齐（已执行）

1. `tools/db/k05-textbook/00_align_textbook_titles.sql`：平台章 7003001→「第1章 概述」、7003003→「第3章 数据链路层」、7003005→「4.6 互联网的路由选择协议」；9 个顶层章节点名称与描述统一为教材口径（7100000–7100009）。
2. `tools/db/k05-textbook/04_align_graph_textbook.sql`：第 4 章 4.6–4.10 五个小节（7100087/7100100/7100106/7100113/7100121）改挂 7100003 直属；对应 `CONTAINS_CHAPTER` 改指向 7100003；原挂 7100004 的归属关系中路由类改挂 4.6（7100087）、SDN 改挂 4.10（7100121）；删除非教材模块节点 7100004 及其章节挂接。
3. Neo4j 重同步：向 `POST /api/v1/graph/ingest` 推送 MySQL 4178 全量快照，返回 `synced_nodes=563, upserted_nodes=563, upserted_relations=2094, pruned_nodes=1`；回读 `/api/v1/graph/course/4178` 为 563 节点 / 2094 边，7100004 已不存在。
4. 教材主表接入：`01_create_textbook_main.sql` 建 `textbook_chapters`；`02_seed_textbook_main.sql` 连续执行两次验证幂等；`03_verify.sql` 返回 `row_count=9, min_no=1, max_no=9, total_clean_chars=514073, null_platform_map=0`，9 章平台标题与教材标题逐字一致（标题一致性检查 0 行）。

对齐后生产读数：

| 指标 | 对齐前 | 对齐后 |
| --- | --- | --- |
| 课程章节（course_chapters） | 30（10 章级 + 20 遗留） | **10**（9 顶层章 + 4.6 小节 7003005） |
| 知识点 | 564 | **563**（移除 7100004） |
| 知识点关系 | 2095 | **2094** |
| 章节知识点挂接 | 385 | **384**（7003005 42→41） |
| 顶层章节点 | 9（2 个旧名） | **9 个全部与教材 9 章标题逐字一致** |
| 第 4 章直属 CHAPTER 子节点 | 6（含 7100004 模块） | **10（4.1–4.10，无额外模块）** |
| 非教材 CHAPTER 子节点 | 1（7100004） | **0** |

结构校验：9 个顶层章名称与教材 9 章完全一致；所有 `^\d+\.\d+` 小节节点的根祖先章号与名称前缀一致（3 个误匹配为概念名「2.4 GHz频段 / 5.8 GHz频段 / 51.840 Mbit/s」，非章节节点）；无重复关系（同 source/target/type 计数 0）。

## 3. 平台自建遗留小节下线（已评估并执行）

评估对象：`course_chapters` 7203001–7203020（20 个平台自建小节）。

| 关联面 | 命中 | 判定 |
| --- | --- | --- |
| 知识点挂接 `chapter_knowledge_points` | 0 | 无挂接 |
| 子章节 `course_chapters.parent_id` | 0 | 无下级 |
| 学习进度/记录/笔记/资源/任务/考试/签到/投票等 13 张表 | 0 | 无学习数据 |
| 章节内容 `chapter_items` | 22 | 占位「图文」摘要（每节约 60–73 字），已归档 |
| 讨论主题 `discussion_topics` | 7 | 章节指向 7203，含 21 条帖子、3 条点赞、2 条举报，已归档 |
| 前端/后端/测试硬编码引用 | 0（仅 seed 脚本历史数据） | 无运行期代码依赖 |

结论：无学习进度与知识点挂接损失；仅存在可离线恢复的演示内容/讨论数据。执行 `tools/db/k05-textbook/05_retire_legacy_subchapters.sql` 后：遗留章节 0、关联内容项 0、关联讨论主题 0；4178 章节剩 10 行（9 章 + 7003005）。需要恢复时导入归档 SQL 即可。

## 4. 服务启动状态（2026-12-17 实测）

`start.bat backend` 启动后 `start.bat status`：MySQL 3306 UP、Redis 6379 UP、Ollama 11434 UP、MinIO 9000 UP (health 200)、Neo4j 7687 UP、EngineHub 8600 UP (kg:ok / retrieval:ok / ft:ok)、API 8080 UP (probe HTTP 200)、Web 5173 UP。

## 5. 未执行 / 不可主张

- K-05 教材主表 `01/02/03` 已于 2026-12-17 在生产库执行通过（9 行 / 514,073 字 / 映射 0 空 / 幂等复跑一致）；本项目开发与内部验收**不以教师签收为前置条件**，签收表仅作可选留档。
- `tools/course/fixtures/knowledge-graph/computer-network-4178` 为归档前历史快照，其中标题/层级/计数（564/2095/385/10 章）**不再代表生产库**；K-02 质量报告与裁决清单仍基于该快照生成，需另行按生产图重算。
- 教师签收栏为空仅表示未做外部留档，不影响本轮交付结论。