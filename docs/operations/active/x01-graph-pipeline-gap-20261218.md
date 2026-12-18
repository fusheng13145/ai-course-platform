# X-01 真图谱构建与版本化资产现状/方案审计（Phase A）

- 日期：2026-12-18
- 范围：`tools/course/`（`template.py`/`package.py`/`pipeline.py`/`cli.py`）、`backend/.../knowledge/api/KnowledgeExtractionController.java`、`ai-engine/src/aicourse_ai/knowledge_graph/`（`api.py`/`ipa.py`/`irem.py`/`repository.py`）。
- 结论先行：已有“课程源模板 → 数据包 → 质量门禁 → 导入 MySQL → Neo4j/EngineHub 同步”的**确定性建图/发布流水线**，但这是**人工整理好的结构化课程源编译**，不是从教材原文自动抽取；`/api/v1/graph/ingest` 是 MySQL 快照向图引擎的幂等写入，IPA/IREM 仍是候选抽取模块，未接入“候选→证据→审核→版本发布→回滚”主链。X-01 仍需完成，不得把现有流水线表述为“已实现自动构建知识图谱”。

## 1. 已有能力（代码核对）

| 能力 | 代码位置 | 当前事实 | 边界 |
| --- | --- | --- | --- |
| 课程源编译 | `tools/course/template.py`、`package.py` | 课程源 JSON（章节/节/知识点/先修/相关）确定性编译为 6 个内容文件 + manifest + batch-ops 建课清单 | 输入是人工整理的课程源，不是教材原文自动抽取；ID/名称/关系由模板规则生成 |
| 三态流水线 | `tools/course/pipeline.py`、`cli.py` | `plan`（只读）/ `apply`（显式 --yes 写入）/ `verify`（计数/一致性/质量门禁） | 能建课、审批、导入、同步、语料重建；有完整性校验，但无图谱“语义版本”与回滚 API |
| 质量门禁 | `tools/db/kg-quality-report.py` | 离线校验数据包与 P0/P1/P2 质量报告；P0 必须通过才导入 | 当前 4178 仍存在教师裁决待办的 P1 项，不能宣称质量全清 |
| 图引擎快照写入 | `ai-engine/.../knowledge_graph/api.py:77` | `POST /api/v1/graph/ingest` 调 `upsert_snapshot`：节点按 ID MERGE、课程出边重建、快照外节点清理 | 是**快照覆盖**，不是抽取；无 provenance/审核状态/版本号字段 |
| Java 侧触发 | `KnowledgeExtractionController.java:150` | `POST /knowledge/ingest` 触发课程全量同步到图引擎 | 写入来源是 MySQL 当前表，不是候选审核区 |
| 候选抽取模块 | `ai-engine/.../knowledge_graph/ipa.py`、`irem.py` | IPA 两阶段抽术语/说明；IREM 五类关系候选；`irem.py` 自述不得表述为已实现有效 IREM | 未接入审核队列/发布流程；小模型判关系能力弱，不能直接把候选写生产图 |
| Neo4j 同步 | MyBatis→Neo4j 同步与一致性入口（既有 L1/D-04 验证） | 课程 4178 已有 MySQL/Neo4j/引擎计数一致校验 | 同步是发布后动作，不等于来源抽取可追溯 |

## 2. 关键缺口

1. **来源不可追溯**：知识点的教材章节/页码/原文片段、抽取模型与 prompt 版本、置信度、抽取时间没有统一沉淀到可审核的 provenance 结构；当前数据包中的 `source` 仅文档级说明。
2. **无候选隔离区**：IPA/IREM 输出无法进入“待审核候选区”，也缺少审核状态（pending/approved/rejected/merged）与审核人/时间；任何脚本都可能直接改生产 JSON 包。
3. **实体消歧/合并规则不完整**：同名知识点、近义词、跨章节重复点缺少可审计的合并/拆分记录；若直接上 LLM 抽取会放大重复和错误先修边。
4. **无图谱语义版本与回滚**：`pipeline verify` 能查当前一致，但没有版本号、变更清单、发布记录与一键回滚到上一版已审核图谱的链路；现有 `git` 只能回滚数据包文件，不能证明运行时发布版本。
5. **未做单章影子运行**：尚未用教材原文跑 1–2 章候选→人工审核→对比现有图谱的闭环，无法量化 precision/recall 与重复率，也无法决定哪些章节适合自动化。

## 3. Phase A/B 落地设计（本轮不改表/不写生产图）

### 3.1 数据契约（设计草案，实施前需评审与迁移）

候选节点/关系至少带：

- `course_id`、`candidate_id`、`entity_type`（point/relation）、`payload`（名称/类型/描述/关系三元组）
- `source_ref`：文档 ID/章节/段落或 chunk ID + 原文片段 `evidence_quote`，支持多证据
- `extractor`：`manual` / `ipa` / `irem` / `llm`，模型名与 `prompt_version`、`extracted_at`
- `confidence`、`dedup_key`（规范化名称/三元组）、`merge_of`（合并指向）
- `review_status`（pending/approved/rejected/merged）、`reviewed_by`、`reviewed_at`、`review_note`
- `graph_version` 与发布批次 ID；生产图谱只读 `approved` 且已发布版本

### 3.2 单章影子运行（Phase A 准备 → Phase B 执行）

1. 在 4178 选 1 个关系密度较高且已有教师标注的章（优先第 3/4 章网络层/链路层），冻结教材原文输入与 chunk 切分记录。
2. 复用现有 `ipa.py` / `irem.py` 生成候选包到隔离目录/表（**不触碰生产数据包与 Neo4j**），保留原始输出与清洗记录。
3. 教师按 `kg-adjudication-4178.md` 口径抽检：候选知识点 precision/recall、关系类型准确率、原文证据命中率、与现有图谱重复/冲突清单。
4. 通过审核的候选进入下一版课程源/数据包，走现有 `pipeline plan → apply → verify` 发布；发布前记录上一版版本号与计数快照。
5. 回滚演练：从版本记录恢复上一版数据包与 MySQL/图引擎，确认计数与课程访问不受影响。

### 3.3 验收（Phase B 出口）

- 1–2 章候选包可从固定输入一键重建，候选证据字段覆盖率 100%（无证据候选不得进入审核通过）。
- 教师审核记录完整；未审核候选不会出现在生产图谱；生产发布只来自 `approved` 版本。
- 形成 precision/recall/重复率与失败案例报告；发布与回滚均在 `verify` 下可复现，P0 质量门禁不退化。
- 不宣称“IREM 已实现/自动构建已达标”，除非上述证据与教师评审通过。

## 4. 当前边界与下一步

- 本轮只完成现状审计与单章影子运行方案；未新增数据库表、未改 `/ingest` 语义、未写生产图。
- 下一步（Phase A 剩余）：确认教师可审核的章节与时间窗，冻结单章输入/切分；随后在 Phase B 落候选隔离 + provenance + 版本/回滚，才进入影子运行。