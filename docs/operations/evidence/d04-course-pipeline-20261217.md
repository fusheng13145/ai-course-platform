# 多课程模板与建图流水线 · 真实联调取证（2026-12-17）

> 任务：D-04 多课程模板与建图流水线复用。
> 结论：把 SC-10 手工验证过的“课程源 → 数据包 + 建课清单 → 建课/审批/激活班/导入/图谱同步/语料重建/汇总校验”固化为 `tools/course/` 四个模块；**DS202 由课程源重新编译后，4 个结构文件与既有包逐字节一致**，真栈 `plan` / `verify` / `apply` 三态全部通过，`apply` 重跑幂等（全部 SKIP 或 skipped），泛化 `export` 对 courseId=4343 自校验通过。后端 / 引擎 / 前端业务代码 0 改动；4178 与 4343 业务数据未变。

## 1. 结构设计（第一性原理，不照搬旧脚本）

| 模块 | 职责 | 关键点 |
| --- | --- | --- |
| `tools/course/package.py` | KG 数据包核心（validate / import / export / SQL / 预检 / 计数） | 由旧 `tools/course/knowledge-graph-demo-data.py` 全量迁入并对外重导出全部符号；**导出不再是 4178 专用**：5 条 SQL、README、默认输出目录、package 名全部按课程 ID/参数实例化；显式 `--course-id` ≠ 4178 且未给 `--output` 返回 exit 2，避免把别的课程覆盖回 4178 目录；CLI 默认 MySQL 端口改 3306（原生 MySQL 84，不再默认 3307）；新增公开 `database_counts()` |
| `tools/course/template.py` | 课程源（version 1 JSON）校验 + 确定性编译 + README/manifest/建课清单渲染 | 一份大纲 = 一个文件（`tools/course/fixtures/course-sources/<key>.json`）；章根/节/叶知识点 ID 连续派生；`pointTypes` 配置重要度与学时；关系顺序固定（CONTAINS_CHAPTER → BELONGS_TO → CONTAINS → 节内先修 → 跨节先修 → RELATED）；先修省略=顺序链、`[]`=无、`[[a,b]]`=显式下标；错误一次列全（未知类型/未知叶子/重名/越界/自环/重复三元组/ID 区间重叠） |
| `tools/course/pipeline.py` | 三态流水线 `plan`（只读）/ `apply`（写入）/ `verify`（只读） | 每步先读现状再决定 WOULD/SKIP/动作，天然幂等；建课复用 `tools/ops/batch_ops`（不造第二套）；质量门禁子进程跑 `tools/db/kg-quality-report.py --package`；`apply` 末尾自动合并 `verify.*` 步骤 |
| `tools/course/cli.py` | 统一入口 | `validate|import|export` 委托 `package.main`；`compile --source --check`；`pipeline plan|apply|verify`；退出码 0/1/2；`apply` 无 `--yes` 直接 exit 2 |
| `tools/course/knowledge-graph-demo-data.py` | 兼容薄壳（约 30 行） | 重新导出 `package.py` 全部公开符号，旧命令与旧测试调用面不变；体量 40,902B → 约 1.2KB，退出 40KB 超大文件棘轮名单 |

服务/管理员凭据只走参数或环境变量（`AI_COURSE_USERNAME/PASSWORD`、`AI_COURSE_ADMIN_USERNAME/PASSWORD`），不写进代码、报告与日志；MySQL 口令仍从 `.env` 读并只注入子进程 `MYSQL_PWD`。

## 2. 课程源与编译等价性

课程源：`tools/course/fixtures/course-sources/data-structures-DS202.json`（由 SC-10 的 DS 大纲转写，含 8 章 / 31 节 / 133 叶子 / 跨节先修 / 关联）。

重新编译 `output= tools/course/fixtures/knowledge-graph/data-structures-4343` 后与 SC-10 既有包比较（sha256 前 16 位）：

| 文件 | 变化 | 说明 |
| --- | --- | --- |
| `chapters.json` | 不变 `5c0d689df8170ff0` | 逐字节一致 |
| `knowledge-points.json` | 不变 `993b69948b894ca2` | 逐字节一致 |
| `relations.json` | 不变 `59dcb62465bfb696` | 逐字节一致 |
| `chapter-points.json` | 不变 `bb418389dbaeebaa` | 逐字节一致 |
| `course.json` | `bc312e7314677c28`（原 `e57aad14…`） | **有意统一**：description 改为 DB 口径“以抽象数据类型为主线、C 风格伪代码为载体的数据结构核心课程：…支持 AI 答疑与学习路径规划。”（修正 SC-10 手工包与 DB 两处不同文本）；其余字段不变 |
| `README.md` | `e16bac418449f6b2` | 改为通用模板（不再写 4178 专属文案） |
| `manifest.json` | 每次生成变（含 generatedAt） | 内容文件全同则不重写，避免时间戳噪声；generator 改 `tools/course/template.py` |
| `tools/course/fixtures/course-manifests/data-structures-DS202.json` | 内容 JSON 同旧，补文件尾换行（717B） | 建课清单由同一课程源渲染 |

编译产物 `validate` ok；`kg-quality-report.py --no-write` 门禁 **PASS P0=0 P1=0 P2=0**（172 节点 / 434 关系）。

## 3. 流水线语义（本批实现）

| 阶段 | 步骤 | 语义 |
| --- | --- | --- |
| `plan`（只读） | source → compile → validate → quality → remote | compile 在内存比较，全部一致报 SKIP，否则 WOULD（列出文件，不落盘）；validate 在临时目录；quality 用 `--no-write`；remote 按 `/teacher/courses` 分页 code+semesterId 找课：不存在则用 batch-ops 归一化+收集远端状态+`build_plan` 出建课摘要；已存在则报审批/激活/班级状态并用临时包做导入 dry-run 预检（conflicts 为空、已有计数与包一致才 OK） |
| `apply`（需 `--yes`） | source → compile（写盘）→ validate → quality（写审计目录 `data/kg-audit/<包名>`）→ create → approve → activateClass → import → syncGraph → rebuildCorpus → verify.* | create：课程不存在则 batch_ops `build_plan`+`execute.apply_plan`，ledger 落 `logs/course-pipeline/<key>-<code>-ledger-<runId>.json`，存在则 SKIP；approve：非 APPROVED 必须有管理员凭据，否则 FAIL 且**不触达导入**；activateClass：无 ACTIVE 班时 `PATCH /teaching-classes/{id} {"status":"ACTIVE"}` 并复查，无任何班 FAIL；import：`import_package(..., apply=True, **mysql)` 且 countsMatch；syncGraph：`POST /knowledge/ingest?courseId=` 必须 `mode=ENGINE` 且 syncedNodes/syncedRelations 等于包数，再拉引擎 `GET /api/v1/graph/course/{id}` 复核 nodes/edges 一致；rebuildCorpus：`POST /rag/course/{id}/build` 非 UNAVAILABLE，随后 lifecycle 校验（mode=ENGINE、stale=0、missing=0、indexedManaged=totalCandidates、totalCandidates ≥ 章节数+1） |
| `verify`（只读） | source → artifacts → validate → quality → course → classes → database → graph → lifecycle | artifacts 发现磁盘包与课程源不一致直接 FAIL（提示先 apply/compile）；course 要求 APPROVED 且 status ACTIVE；classes 至少 1 个 ACTIVE；database 用 `database_counts` 与包 expected 四键相等；graph 引擎 nodes/edges 等于包；lifecycle 同 apply；结论 `VERIFY_OK/VERIFY_FAILED` |

判定：plan → `PLAN_READY/PLAN_BLOCKED`；apply → `APPLY_OK/APPLY_FAILED`；verify → `VERIFY_OK/VERIFY_FAILED`。报告可 `--report` 落 JSON。

## 4. 真栈实测（本机原生栈，非 Docker）

前置：MySQL 3306、Redis 6379、Neo4j 7687、Ollama 11434 既存；本轮拉起 MinIO 9000、EngineHub 8600、后端 API 8080（`mvnw spring-boot:run -Plocal`，`functional` 姿态）。账号口令经 env 注入，报告与日志不落口令。

| 场景 | 命令（简） | 实测结果 |
| --- | --- | --- |
| `plan`（DS202 已存在） | `pipeline plan --source …/data-structures-DS202.json` | **PLAN_READY**：compile SKIP；validate OK；quality OK `PASS P0=0 P1=0 P2=0 172/434`；remote exists=true courseId=4343 APPROVED/ACTIVE approveRequired=false activateRequired=false classCount=1 activeClassCount=1；importPreflight conflicts=[] existingCounts=包计数 39/172/434/336 |
| `verify`（DS202） | `pipeline verify` | **VERIFY_OK**（9 步全 OK）：artifacts OK；database 39/172/434/336；graph 172/434；lifecycle stale=0 missing=0；报告 `logs/test-runs/d04-verify.json` |
| `apply`（DS202 幂等重跑） | `pipeline apply --yes` | **APPLY_OK**（19 步全 OK）：compile SKIP、create SKIP（课程 4343 已存在）、approve SKIP、activateClass SKIP（1 个 ACTIVE 班）、import OK（before/after 均 39/172/434/336）、syncGraph OK（mode=ENGINE、syncedNodes=172、syncedRelations=434、引擎 172/434）、rebuildCorpus OK（total=40 added=0 updated=0 skipped=40 removed=0）、verify.* 全 OK；报告 `logs/test-runs/d04-apply.json` |
| `plan`（不存在的新课程分支） | 探针课程源 code `ZZ999` / 包名 `probe-course-9999` / id 9999（放在 `logs/`，不入库） | **PLAN_READY**：compile WOULD（列出 8 个待写文件）；remote WOULD exists=false approveRequired=true；batchPlan `courseCreate=1 build=1`，warning“未命中课程库定义，将由服务端按 code/name 生成兼容定义”；**确认未生成** `tools/course/fixtures/knowledge-graph/probe-course-9999` 与 `tools/course/fixtures/course-manifests/probe-course-ZZ999.json`，未建课；报告 `logs/test-runs/d04-plan-new.json` |
| 泛化 `export`（真库 4343） | `python tools/course/cli.py export --course-id 4343 --output logs/test-runs/export-4343 --port 3306` | exit 0：`ok:true, errors:[], sourceCourseId:4343, chapters 39, knowledgePoints 172, relations 434, chapterPoints 336`；导出目录自带 validate 通过；SQL 中 `id = 4343` / `course_id = 4343`（单测断言无 4178 字样） |

未跑 / 不可主张：
- `apply` 的“新建课程 → 审批 → 激活默认班”分支在真栈只跑了 `plan`（WOULD）；写入路径由 `test_course_pipeline.py` 的假客户端覆盖（新建 5101、审批、激活班、导入、同步、语料、ledger 落盘、重跑幂等）。**未在真库新建第三门课**。
- 未接 UI 入口（CLI/脚本工具，教师侧无页面）。
- 本轮未复跑后端 Maven 全量（业务代码 0 改动）。

## 5. 自动化测试

新增 23 例（全部通过）：

- `tools/tests/test_course_template.py`（15 例）：DS 源编译与仓库既有包 6 个内容文件逐字节一致；manifest（除 generatedAt）与建课清单逐字节一致；编译产物 validate（39/172/434/336）；`sync_artifacts(apply=False).changed == []`；合成小课程编译结构与计数（3 章 / 6 点 / 11 关系 / 11 挂接，ID 连续、各关系类型计数）；`sync_artifacts` 写盘与幂等（再跑 changed=[]；改一个叶子描述仅 `knowledge-points.json`+`manifest.json` 变化）；`prereq=[]` 去顺序链；未知叶子/重名/未知类型/越界/重复三元组/ID 区间重叠均报错；`export` 对 course_id=4343 假数据生成 SQL/README/manifest 均不含 4178；`export --course-id 4343` 缺 `--output` 返回 2；薄壳重新导出旧符号。
- `tools/tests/test_course_pipeline.py`（8 例）：plan 只读且新课程 PLAN_READY（compile WOULD、不落文件、不建课）；apply 后 plan 全 SKIP（compile SKIP、approveRequired=false、importPreflight OK）；apply 全链路 APPLY_OK（course 5101 APPROVED/ACTIVE、班 ACTIVE、DB 3/6/11/11、syncedNodes 6 / syncedRelations 11、lifecycle 4/4、包/清单/ledger 落盘）；重跑幂等（compile/create/approve/activateClass 全 SKIP、课程/班不增）；verify 抓 lifecycle stale=1 → VERIFY_FAILED；verify 抓课程源漂移 → artifacts FAIL；待审批课程无管理员凭据 → approve FAIL 且不触达导入/不写计数；CLI `apply` 无 `--yes` 返回 2 与 `compile --check` 缺产物返回 1。

门禁：`pytest tools/tests -q` → **302 passed, 3 skipped, 15 subtests passed**（原 279，+23）。结构守卫 `tools/ci/check-structure.py` 通过；重构棘轮 `tools/ci/check-refactor-baseline.py` 通过。

## 6. 复现命令

```powershell
python tools\course\cli.py compile --source demo-data\course-sources\data-structures-DS202.json --check
python tools\course\cli.py pipeline plan   --source demo-data\course-sources\data-structures-DS202.json --base-url http://127.0.0.1:8080/api --engine-url http://127.0.0.1:8600 --port 3306 --report logs\test-runs\d04-plan.json
python tools\course\cli.py pipeline verify --source demo-data\course-sources\data-structures-DS202.json --base-url http://127.0.0.1:8080/api --engine-url http://127.0.0.1:8600 --port 3306 --report logs\test-runs\d04-verify.json
# apply 需教师凭据与管理员凭据（环境变量注入，勿写进命令历史/文档）：
#   AI_COURSE_USERNAME / AI_COURSE_PASSWORD / AI_COURSE_ADMIN_USERNAME / AI_COURSE_ADMIN_PASSWORD
python tools\course\cli.py pipeline apply  --source demo-data\course-sources\data-structures-DS202.json --base-url http://127.0.0.1:8080/api --engine-url http://127.0.0.1:8600 --port 3306 --yes
python tools\course\cli.py export --course-id 4343 --output logs\test-runs\export-4343 --port 3306
```

（`logs/` 已 gitignore；本轮真栈报告与探针脚本为本地演练资产，不入库。）

## 7. 不可宣称 / 边界

- 课程源模板是**确定性编译**（大纲 → 结构化包），不是 LLM 自动抽取图谱；大纲内容仍由人编写。
- 流水线只覆盖 KG 数据包 + 建课 + 语料链路，不包含选课/作业/考试/题库（仍按 SC-10 的手工或 batch-ops 路径）。
- `apply` 新建课程分支的真栈证据仅到 `plan` WOULD；不可宣称“第三门课已在真库端到端建好”。
- 质量门禁读的是 `kg-quality-report.py` 的包级门禁（P0=0/P1=0/P2=0）；P1 存量豁免口径未变。