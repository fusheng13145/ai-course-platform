# 数据字典 · 4178 数据集

## entities.csv
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| entity_id | int | 知识点 ID，唯一主键 |
| entity_type | str | CHAPTER/MODULE/CONCEPT/PRINCIPLE/SKILL |
| name | str | 知识点名称 |
| course_id | int | 所属课程 ID（4178） |
| parent_id | int/null | 父节点 ID（层级结构） |
| importance | int | 重要度（1–10） |
| order_index | int | 排序序号 |
| difficulty_level | str/null | 难度等级 |
| estimated_time | int | 预计学习时长（分钟） |
| chapter_ids | str | 挂接章节 ID，多个用 `;` 分隔 |
| description | str | 知识点描述 |

## relations.csv
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| relation_id | int | 关系 ID，唯一主键 |
| source_id / target_id | int | 源/目标知识点 ID |
| source_name / target_name | str | 冗余名称，便于阅读 |
| relation_type | str | PREREQUISITE（先修）/ RELATED（相关）/ CONTAINS / BELONGS_TO 等 |
| strength | float | 关系强度 0–1（缺失时为默认值） |
| is_quarantined | bool | 是否被隔离（不参与推理） |
| description | str | 关系证据/说明 |

## chapters.csv / chapter-points.csv
- `chapters.csv`：章节主表（chapter_id、title、parent_id、order_index、duration、is_published 等）。
- `chapter-points.csv`：章节与知识点多对多挂接（chapter_id、knowledge_point_id 及冗余名称）。

## qa-pairs.jsonl
每行一个 JSON 对象：
| 字段 | 说明 |
| --- | --- |
| qa_id | 题号 CN-001…CN-100 |
| question / reference_answer | 题干与参考答案 |
| keywords | 判分关键词列表 |
| chapter / domain / difficulty | 章节归属、领域、难度（easy/medium/hard） |
| source | 题目出处说明 |
| origin | existing（既有题）或 ai_draft（AI 起草） |
| human_reviewed | 是否经真人审题复核（当前全部 false） |
