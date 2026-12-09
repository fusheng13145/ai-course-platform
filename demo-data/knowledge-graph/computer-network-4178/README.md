# 计算机网络 4178 知识图谱演示数据包

这是 AI 助教平台《计算机网络》课程 `4178` 的可移植知识图谱核心快照，用同一份数据
复现课程章节、知识点、语义关系及平台章挂接。

## 数据规模

| 数据 | 条数 |
| --- | ---: |
| 课程 | 1 |
| 平台章节 | 10 |
| 知识点节点 | 564 |
| 语义关系 | 2095 |
| 平台章节挂接 | 385 |

知识点类型：`{"CHAPTER": 227, "CONCEPT": 295, "MODULE": 12, "PRINCIPLE": 17, "SKILL": 13}`

关系类型：`{"BELONGS_TO": 1292, "CONTAINS": 181, "CONTAINS_CHAPTER": 218, "PREREQUISITE": 105, "RELATED": 299}`

重复显示名：路由算法与协议 (MODULE/CHAPTER)。如果显示名相同但 `pointType` 或层级不同，导入器会保留，
不按名称错误合并。

## 导入

前置条件：

1. 目标数据库已执行项目当前 Flyway 迁移，并存在 `course_id=4178` 的课程。
2. 目标课程的知识点 ID 与章节 ID 未被其他课程占用。
3. 使用数据库账号运行命令；默认从仓库 `.env` 的 `MYSQL_ROOT_PASSWORD` 取值，也可
   通过环境变量 `MYSQL_PWD` 提供，工具不会打印口令。

先校验数据包并执行 dry-run：

```powershell
python scripts/knowledge-graph-demo-data.py validate
python scripts/knowledge-graph-demo-data.py import --port 3307
```

确认无冲突后再写入：

```powershell
python scripts/knowledge-graph-demo-data.py import --port 3307 --apply
```

导入只新增或更新本数据包中的图谱记录，不删除课程中的其他记录。重复导入使用固定 ID、
关系唯一键和章节挂接唯一键执行幂等更新。

如需导入到另一门已存在的课程，可显式指定目标课程：

```powershell
python scripts/knowledge-graph-demo-data.py import --port 3307 --target-course-id 9001
```

目标课程中的教师归属不会被写入或修改。

## 重新导出

```powershell
python scripts/knowledge-graph-demo-data.py export --port 3307
```

## 文件

- `course.json`：公开课程元数据。
- `chapters.json`：10 个平台章节，包含第 4 章下的“路由算法与协议”子章。
- `knowledge-points.json`：图谱节点、层级、类型、描述和学习参数。
- `relations.json`：先修、相关、包含、章节归属等有向关系及证据说明。
- `chapter-points.json`：平台章节与图谱节点的挂接。
- `manifest.json`：数量、文件 SHA-256、隐私边界和已知问题。

## 隐私与版权边界

数据包不包含教师或学生身份、账号、选课、成绩、AI 对话、教学资源或教材全文。
知识点描述最大允许 500 字符，只用于节点释义和短证据。

## 已知边界

- 本包是当前 MySQL 图谱快照，不等于“知识图谱构建流程已完成”或“语义关系全部正确”。
- 数据包不包含教材 DOCX、RAG 文档切片、练习题库、作业、考试或媒体资源。
- 语义关系的证据说明来自现有平台快照，仍需教师按课程口径抽检。
