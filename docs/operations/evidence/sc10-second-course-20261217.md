# 第二门课复制 · 真实联调取证（2026-12-17）

> 任务：SC-10 第二门课复制（《数据结构》DS202，courseId=4343）。
> 结论：**建课 → 图谱 → 语料 → 选课 → 作业 → 考试 → AI 答疑 → 追溯 全链路真栈通过**，后端 / 引擎 / 前端 **业务代码 0 改动**；仅修复一处数据包工具缺口（校验/导入不再写死 4178）。4178 数据未受影响（30 章节 / 564 点 / 2095 关系 / 385 挂接）。

## 1. 决策（原 D-05 待确认项，按用户授权自行决断）

| 项 | 决策 | 理由 |
| --- | --- | --- |
| 课程 | 《数据结构》，code `DS202`，4.0 学分，计算机类，中等，semesterId=2（2026-2027-1），enrollmentType=FREE，maxStudents=60 | 计算机专业核心先修课，与 4178《计算机网络》同院（collegeId=1）便于同院教师复制 |
| 负责人 | `ts02`（id=1002，college=1，非 4178 负责人） | 验证“另一位教师独立复制”，不是原负责人自导自演 |
| 教学班 | 沿用审批后系统自动生成的默认班 `DS202-DEFAULT`（id=210），PATCH 为 ACTIVE | 不再用 batch-ops 另建，走产品真实路径 |
| 章节归属 | 章节由 KG 数据包统一带出（39 个平台章节：8 章 + 31 节，含自编讲义正文作 RAG 语料） | 章节与知识点同源，保证挂接一致 |
| 数据包 | `tools/course/fixtures/knowledge-graph/data-structures-4343/`（172 点 / 434 关系 / 336 挂接） | 同 schema 第二门课包，供复跑/移植 |

## 2. 工具缺口与修复（唯一代码改动）

`tools/course/knowledge-graph-demo-data.py` 的 `validate_package` 原先写死 `PACKAGE_NAME`、`SOURCE_COURSE_ID=4178`、`course.id==4178` 与行级 `courseId==4178`，导致第二门课包无法校验/导入。改为按 manifest 识别身份：

- `manifest.package` 非空且必须等于数据包目录名；
- 课程 ID 取 `manifest.source.courseId`（整数），`course.json.id` 与全部章节/知识点行 `courseId` 必须与之一致；
- 4178 包行为不变（10 章 / 564 点 / 2095 关系 / 385 挂接校验通过）。

测试：`tools/tests/test_knowledge_graph_demo_data.py` 新增 4 例——第二门课包校验（4343 / 39 / 172 / 434 / 336）、目录名与 `manifest.package` 不一致必须报错、`source.courseId` 与 `course.json` 不一致必须报错、描述 ≤500 且不含身份/成绩/对话键。文件体积 40,902B < 40KB（40960B）棘轮门限。

## 3. 执行步骤与实测读数

前置：MySQL 3306、Neo4j 7687、Ollama 11434 常驻；MinIO 9000、EngineHub 8600、后端 8080（`run-backend-for-e2e.py functional`）为本轮启动。

| 步骤 | 命令 / 接口 | 实测结果 |
| --- | --- | --- |
| 1 建课清单 | `tools/course/fixtures/course-manifests/data-structures-DS202.json` | batch-ops `plan`：courses=1 / courseCreate=1 / errors=0 |
| 2 批量建课 | `python tools/ops/batch-ops.py apply --apply --yes`（ts02） | SUCCESS，`course_create id=4343 code=DS202`；ledger `logs/batch-ops/sc10-data-structures.json` |
| 3 审批 + 启用教学班 | admin `POST /courses/4343/approve`；ts02 `PATCH /teaching-classes/210` | PENDING→APPROVED/ACTIVE，approvedBy=1；默认教学班 210 `DS202-DEFAULT` ACTIVE；`course_definitions` 自动生成 id=129（DS202，ACTIVE） |
| 4 越权隔离 | teacher(id=2) `POST /teacher/courses/4343/chapters` | 403（非本课程教师不可写） |
| 5 数据包 | `tools/course/fixtures/knowledge-graph/data-structures-4343/`（course/chapters/knowledge-points/relations/chapter-points/manifest/README） | validate ok；`kg-quality-report.py` **PASS P0=0 P1=0 P2=0**（172 节点 / 434 关系，报告落 `data/kg-audit/data-structures-4343/`） |
| 6 图谱导入 | `knowledge-graph-demo-data.py import --package … --target-course-id 4343 --port 3306 --apply` | dry-run conflicts=[] canApply=true；apply 后 DB：章节 39 / 知识点 172 / 关系 434 / 挂接 336，countsMatch=true |
| 7 同步 Neo4j | ts02 `POST /knowledge/ingest?courseId=4343` | 200 `mode=ENGINE syncedNodes=172 syncedRelations=434`；`GET /api/v1/graph/course/4343` 172 节点 / 434 边 |
| 8 学习路径 | ts02 `POST /knowledge/path/plan` 队列先进先出特性→无权图最短路径 BFS | found=true，2 hops（8211030→8211076→8211086，均为 PREREQUISITE 边） |
| 9 语料重建 | ts02 `POST /rag/course/4343/build` | 候选 40 篇（课程简介 1 + 章节 39）→ 新增 39 / 跳过 1 / 更新 0 / 移除 0；indexedChunks=40；corpusVersion=`24df20a97cd79771` |
| 10 生命周期 | ts02 `GET /rag/course/4343/lifecycle` | totalCandidates=40，indexedManaged=40，missing=[] stale=[] unmanaged=[]，语料版本一致 |
| 11 学生选课 | student(id=4) `POST /student/courses/4343/enroll` | 200，FREE 课程直接 APPROVED/active（enrollment 7026764） |
| 12 作业 | ts02 创建（章节 8200011「2.1 线性表的定义与顺序存储（顺序表）」）→发布；student 提交；ts02 `PUT /teacher/assignments/7010287/submissions/7015349` 打 88 分 | 作业 7010287 PUBLISHED；提交 7015349 SUBMITTED→GRADED 88.00；学生 result 返回 score=88.0 与评语 |
| 13 题库 | ts02 `POST /questions/create` ×3（2 单选 + 1 判断，10/10/5 分） | id 47180135 / 47180136 / 47180137 |
| 14 组卷发布 | ts02 `auto-compose`（2 单选 + 1 判断）→ `publish` → admin `approve` | paper 7207121，3 题，total_score=25.00；PENDING_REVIEW→PUBLISHED |
| 15 考试 | student `start` → `questions` → `auto-save` → `submit`（按乱序 optionOrder 还原作答）→ ts02 `auto-grade` | session 7008840：3 题、不泄露答案；提交即判 **GRADED 25.00 / 100%**；result 200。第 2 次尝试 session 7008841 同样 25.00 / attempt 2（maxAttempts=2 内）；两项均 GRADED |
| 16 AI 答疑（无上下文） | student `POST /ai/qa/ask`「循环队列为什么要牺牲一个存储单元？队满和队空分别怎么判断？」courseId=4343 | 200 `mode=ENGINE`，sources=5，全部为 4343 章节（3.2/3.1/第3章/1.2/2.1）；答案与讲义一致（牺牲单元区分队空/队满，(rear+1)%MaxSize==front / front==rear） |
| 17 AI 答疑（章节+知识点上下文） | courseId=4343，chapterId=8200025（5.6），knowledgePointId=8211065（哈夫曼树的构造过程） | 200 `mode=ENGINE`，sources=10，context 正确回传 chapterPath 与知识点；答案给出构造步骤、2n-1 结点、WPL=Σ(wi×li) 且等于全部非叶结点权值之和 |
| 18 跨课程隔离 | 在 4343 问 4178 的「TCP 三次握手的过程是什么？」 | 来源全为 4343 章节（未见任何 4178 文档），回答「无法基于课程知识库回答。课程资料中没有关于 TCP 三次握手的内容。」 |
| 19 追溯落库 | `tools/ops/ai-trace-query.py --session bfd49565-…` + SQL | assistant 消息带 trace_id（fb5fac9d… / 69543cd7…）与 corpus_version=`24df20a97cd79771`（= 步骤 9 版本）；`ai_call_logs` 3 条：provider `router(ollama)`、model `qwen2.5:7b-instruct`、success=1、duration_ms 11097/5855/862、token 850+146 / 1454+234 / 794+23；反查脚本列出 10 条来源与分数 |

## 4. 工时评估（对照 SC-10 验收「8 人时」）

- 一次性投入（不在单课复制工时内）：数据包人工编写（8 章 31 节 133 叶子、434 关系）+ 校验/导入器泛化 1 处 + 4 例测试。
- 单课复制操作链实测：建课清单→apply→审批→导入→ingest→语料重建→生命周期复查→作业→考试→AI 答疑→追溯，全部在本轮一次会话内跑通；按人工照做（含阅读文档与等待）估算 **≤2 人时**，满足 ≤8 人时目标。
- 后续第三门课起：只需新建 `tools/course/fixtures/course-manifests/<key>.json` 与同 schema 数据包，**无需改代码**。

## 5. 复现命令

```powershell
python tools\ops\batch-ops.py plan
python tools\ops\batch-ops.py apply --apply --yes
python tools\course\knowledge-graph-demo-data.py validate --package demo-data\knowledge-graph\data-structures-4343
python tools\db\kg-quality-report.py --package demo-data\knowledge-graph\data-structures-4343 --out-dir data\kg-audit\data-structures-4343
python tools\course\knowledge-graph-demo-data.py import --package demo-data\knowledge-graph\data-structures-4343 --target-course-id 4343 --port 3306 --apply
python logs\test-runs\sc10_approve.py
python logs\test-runs\sc10_graph_corpus.py
python logs\test-runs\sc10_teach_drill.py
python logs\test-runs\sc10_after.py
```

（`logs/` 已 gitignore；脚本为本地演练资产，不入库。）

## 6. 不可宣称 / 边界

- 数据包内容是课程组按通用《数据结构》教学大纲**人工编写**，不是 LLM 抽取；不宣称「知识图谱已构建」或「IREM 已实现」。
- 本轮为 **API 级真栈联调**（真实登录 Cookie + MySQL + Neo4j + EngineHub + 对象存储），未做该课程的浏览器逐页点击 e2e；前端页面级回归沿用 4178 的 69/69 结果，不宣称“第二门课前端已点验”。
- 测试用数据保留在库：课程 4343、教学班 210、作业 7010287、试卷 7207121、2 次考试会话、1 条选课、2 个 AI 会话与 6 条消息（作为第二门课的示例内容，未清理）。
- 生成答案的模型为本地 Ollama `qwen2.5:7b-instruct`（`router(ollama)`），非 DeepSeek 云端；DeepSeek 402 额度问题（D-01）未在本轮处理。