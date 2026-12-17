# 数据结构 4343 知识图谱数据包

这是 AI 助教平台《数据结构》（课程编号 4343，课程代码 DS202）的可移植知识图谱数据包，
由课程源 `tools/course/fixtures/course-sources/data-structures-DS202.json` 经 `tools/course/template.py` 编译生成：
用同一份数据复现课程章节、知识点、语义关系及平台章节挂接。

## 数据规模

| 数据 | 条数 |
| --- | ---: |
| 章节（8 章 + 31 节） | 39 |
| 知识点（章级 + 节级 CHAPTER 节点 + 133 个叶子） | 172 |
| 知识点关系 | 434 |
| 章节-知识点挂接 | 336 |

知识点类型：CHAPTER 39、CONCEPT 50、PRINCIPLE 31、SKILL 52。

关系类型：BELONGS_TO 133、CONTAINS 133、CONTAINS_CHAPTER 31、PREREQUISITE 103、RELATED 34。

## 导入

先校验数据包并做 dry-run（不写库）：

```powershell
python tools/course/cli.py validate --package tools/course/fixtures/knowledge-graph/data-structures-4343
python tools/course/cli.py import --package tools/course/fixtures/knowledge-graph/data-structures-4343
```

确认无冲突后写入 MySQL：

```powershell
python tools/course/cli.py import --package tools/course/fixtures/knowledge-graph/data-structures-4343 --apply
```

导入只新增或更新本数据包中的图谱记录，不删除目标课程已有数据；目标课程须先存在
（建课清单 `tools/course/fixtures/course-manifests/data-structures-DS202.json`，可交给 `python tools/ops/batch-ops.py plan|apply`）。
导入完成后由课程负责人调用 `POST /knowledge/ingest?courseId=4343` 把 MySQL 快照同步到图谱存储，
再调用 `POST /rag/course/4343/build` 重建该课程语料。
整条建课链路可用 `python tools/course/cli.py pipeline plan|apply|verify --source tools/course/fixtures/course-sources/data-structures-DS202.json` 串联。

## 文件

- `course.json`：课程元数据（1 条）。
- `chapters.json`：平台章节（39 条；8 个章根 + 31 个下属节，含讲义正文 content，作为语料来源）。
- `knowledge-points.json`：知识点（172 条）。
- `relations.json`：关系（434 条；含章节归属、包含与先修/相关语义边）。
- `chapter-points.json`：平台章节与知识点挂接（336 条）。
- `manifest.json`：条数与 SHA-256 校验。

## 隐私与版权边界

- 不含教师/学生身份、账号、会话、选课、成绩、AI 对话或教材全文：本包正文为教学大纲级自编讲义，不摘录教材原文。
- `description` 均不超过 500 字符；关系三元组、章节挂接均唯一。

## 已知边界

- 本包由课程源模板编译生成（非 LLM 抽取），章节正文、知识点与关系由课程组按教学大纲编写，
  仍建议任课教师抽检语义关系；不宣称「知识图谱已构建」或「IREM 已实现」。
- 本包不含题库、作业、考试或媒体资源；这些由建课后的联调单独创建。
