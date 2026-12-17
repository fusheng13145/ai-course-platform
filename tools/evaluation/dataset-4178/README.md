# 《计算机网络》4178 数据集（K-03）

> 生成时间：2026-12-17｜生成脚本：`tools/evaluation/build-dataset-4178.py`
> 数据源：`demo-data/knowledge-graph/computer-network-4178/`（只读基准）+ `tools/evaluation/qa-set-4178-100.json`

| 文件 | 行数 | 说明 |
| --- | ---: | --- |
| `entities.csv` | 564 | 知识点实体（chapter_ids 为章节挂接汇总） |
| `relations.csv` | 2095 | 实体关系（含类型、强度、描述） |
| `chapters.csv` | 10 | 平台章节（textbook_title 按教材 9 章权威标题；snapshot_title 为快照原值） |
| `chapter-points.csv` | 385 | 章节—知识点挂接 |
| `qa-pairs.jsonl` | 100 | 问答评测对（10 题既有 + 90 题 AI 起草，全部 `human_reviewed=false`） |
| `data-dictionary.md` | — | 字段口径与数据字典 |
| `annotation-spec.md` | — | 标注规范 |
| `quality-report.md` | — | 数据质量摘要（引用 `data/kg-audit` 报告） |

实体类型：{'CHAPTER': 227, 'CONCEPT': 295, 'MODULE': 12, 'PRINCIPLE': 17, 'SKILL': 13}
关系类型：{'BELONGS_TO': 1292, 'CONTAINS': 181, 'CONTAINS_CHAPTER': 218, 'PREREQUISITE': 105, 'RELATED': 299}
课程：4178 计算机网络（CN202，2026秋）

**使用边界**：`qa-pairs.jsonl` 中 90 题为 AI 起草、尚未经真人审题；整份数据集未经教师签收与正式发布，仅作 K-03 工作底稿与内部评测使用，不得称为“已验收数据集”。
