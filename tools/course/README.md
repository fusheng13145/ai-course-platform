# tools/course · 课程数据包与建图流水线

把「一门课的课程源」固化成可复用、可重跑、可校验的建图链路：

```
课程源 JSON ──compile──▶ 图谱数据包（7 文件）+ batch-ops 建课清单
                │
                └─pipeline plan / apply / verify─▶ 建课 → 审批 → 激活默认班
                                                   → 导入 MySQL → 同步图谱引擎
                                                   → 重建语料索引 → 汇总校验
```

旧脚本 `tools/course/knowledge-graph-demo-data.py` 已改为兼容层（重新导出 `package.py` 的全部符号），
行为不变；新代码统一走 `python tools/course/cli.py ...`。

## 模块

| 文件 | 职责 |
| --- | --- |
| `package.py` | 数据包导出 / 离线校验 / 幂等导入（dry-run 默认）；课程编号参数化，不写死 4178 |
| `template.py` | 课程源校验与确定性编译（大纲 → 章节 / 知识点 / 关系 / 挂接 / README / manifest / 建课清单） |
| `pipeline.py` | 三态流水线 `plan`（只读）/ `apply`（写入，需 `--yes`）/ `verify`（只读汇总校验） |
| `cli.py` | 统一命令行入口 |

## 命令

```powershell
# 1) 离线工具（等价于旧 tools/course/knowledge-graph-demo-data.py）
python tools/course/cli.py validate --package tools/course/fixtures/knowledge-graph/data-structures-4343
python tools/course/cli.py import   --package tools/course/fixtures/knowledge-graph/data-structures-4343           # dry-run
python tools/course/cli.py import   --package tools/course/fixtures/knowledge-graph/data-structures-4343 --apply
python tools/course/cli.py export   --course-id 4343 --output logs/export-4343 --port 3306

# 2) 课程源 → 数据包 + 建课清单（--check 只比较，过期退出码 1）
python tools/course/cli.py compile --source tools/course/fixtures/course-sources/data-structures-DS202.json
python tools/course/cli.py compile --source tools/course/fixtures/course-sources/data-structures-DS202.json --check

# 3) 建图流水线（默认连本机 8080 后端 / 8600 引擎 / 3306 MySQL）
python tools/course/cli.py pipeline plan   --source tools/course/fixtures/course-sources/data-structures-DS202.json \
    --username ts02 --password *** --report logs/test-runs/plan.json
python tools/course/cli.py pipeline apply  --source ... --username ts02 --password *** --yes \
    [--admin-username admin --admin-password ***]
python tools/course/cli.py pipeline verify --source ... --username ts02 --password ***
```

凭据读取顺序：命令行参数 → 环境变量（`AI_COURSE_USERNAME` / `AI_COURSE_PASSWORD`，
管理员 `AI_COURSE_ADMIN_USERNAME` / `AI_COURSE_ADMIN_PASSWORD`）；不会写进报告。
MySQL 口令取环境变量 `MYSQL_PWD` 或仓库 `.env` 的 `MYSQL_ROOT_PASSWORD`，只进子进程环境。

## 课程源字段（version 1）

```jsonc
{
  "version": 1,
  "key": "data-structures",              // 建课清单 key，也是文件名前缀
  "packageName": "data-structures-4343", // 数据包目录名（manifest.package 必须等于它）
  "course": { "id", "code", "name", "year", "status", "credits", "category",
              "semester", "difficulty", "description", "approvalStatus",
              "questionPracticeEnabled" },
  "bringup": { "semesterId", "plannedSections", "enrollmentType", "maxStudents" },
  "ids": { "chapterRoot", "sectionChapter", "chapterPoint", "sectionPoint",
           "leafPoint", "relation" },     // 各实体 ID 连续分配的起点
  "pointTypes": { "CONCEPT": { "importance", "estimatedTime" }, ... },  // 可省略，默认 CONCEPT/PRINCIPLE/SKILL
  "chapters": [{
    "title", "overview",
    "sections": [{
      "title", "content",
      "prereq": [[a, b]],   // 本节叶子下标对；省略 = 顺序链；[] = 不要节内先修
      "points": [{ "name", "type", "description" }]
    }]
  }],
  "prerequisites": [["名称A", "名称B"]],  // 跨节先修（PREREQUISITE, 0.75）
  "related": [["名称A", "名称B"]]         // 相关关系（RELATED, 0.5）
}
```

编译规则（与旧 SC-10 产物逐字节一致，见 `tools/tests/test_course_template.py`）：

- 章根：章节 `chapterRoot+i`，知识点 `chapterPoint+i`（CHAPTER，importance 10，45 分钟）。
- 节：章节 `sectionChapter+n`，知识点 `sectionPoint+n`（CHAPTER，importance 7，20 分钟，
  描述取节正文前 160 字）；节章 `parentId` 挂在同章根章下。
- 叶子：`leafPoint+n`，类型取 `pointTypes` 配置（importance / estimatedTime），`parentId` 为节级点。
- 关系顺序固定：节→章根 `CONTAINS_CHAPTER`；叶子→节点 `BELONGS_TO`；节点→叶子 `CONTAINS`；
  节内先修 `PREREQUISITE 0.7`；跨节先修 `PREREQUISITE 0.75`；`RELATED 0.5`。
- 挂接：章章挂全章（章点 + 各节点 + 叶子），节章挂本节（节点 + 本节叶子）。
- 叶子名全局唯一；ID 区间重叠、关系三元组重复、未知叶子 / 未知类型一律编译前拒绝。
- 所有描述 ≤ 500 字符；JSON UTF-8、`indent=2`、末尾换行。

## 流水线步骤

| 步骤 | plan | apply | verify | 说明 |
| --- | --- | --- | --- | --- |
| `source` | ✓ | ✓ | ✓ | 课程源加载与结构校验 |
| `compile` / `artifacts` | 只比较 | 写有变化的文件 | 只比较（不一致即 FAIL） | 数据包 6 个内容文件未变时不重写 manifest（避免时间戳噪声） |
| `validate` | 临时目录校验 | 校验磁盘包 | 校验磁盘包 | `package.validate_package` |
| `quality` | `--no-write` | 写 `data/kg-audit/<包名>/` | `--no-write` | `tools/db/kg-quality-report.py` 门禁 PASS |
| `remote` / `course` | 查课程是否存在/审批/教学班 | 同左 | 审批=APPROVED 且 status=ACTIVE | 按 `code` + `semesterId` 匹配 |
| `create` | 规划 batch-ops | 课程不存在时调用 `batch_ops.execute.apply_plan` 建课 | — | 复用批量运维的 ledger（`logs/course-pipeline/`） |
| `approve` | 报告 `approveRequired` | 待审批时用管理员会话 `POST /courses/{id}/approve` | — | 无管理员凭据则停在此步 |
| `activateClass` | 报告 `activateRequired` | 无 ACTIVE 教学班时 `PATCH /teaching-classes/{id}` | 至少 1 个 ACTIVE 班 | 审批后自动生成的默认班为 DRAFT |
| `import` / `importPreflight` | 课程已存在时 dry-run 预检 | `import_package(..., apply=True)` 并核对计数 | `database_counts` == 包计数 | 只 upsert 本包记录，不删其他数据 |
| `syncGraph` | — | `POST /knowledge/ingest?courseId=` 且核对 `syncedNodes/syncedRelations`，再查引擎 `/api/v1/graph/course/{id}` | 引擎 nodes/edges == 包计数 | 引擎不可达或降级即 FAIL |
| `rebuildCorpus` / `lifecycle` | — | `POST /rag/course/{id}/build` + lifecycle 一致性 | lifecycle 一致性 | `mode=ENGINE`、`stale=0`、`missing=0`、`indexedManaged==totalCandidates`、`totalCandidates >= 1+章节数` |
| `verify.*` | — | apply 末尾自动执行并合并结果 | 全量执行 | 任一 FAIL → `APPLY_FAILED` / `VERIFY_FAILED` |

判定：`plan` → `PLAN_READY` / `PLAN_BLOCKED`；`apply` → `APPLY_OK` / `APPLY_FAILED`；
`verify` → `VERIFY_OK` / `VERIFY_FAILED`。退出码 0 为全部通过，1 为失败，2 为参数/登录错误。

## 幂等与恢复

- 每步先读现状再决定动作：课程已存在则 `create=SKIP`，已审批则 `approve=SKIP`，
  已有 ACTIVE 班则 `activateClass=SKIP`，磁盘产物一致则 `compile=SKIP`。
- 导入按固定 ID / 唯一键 upsert；图谱摄取是「MySQL 为准的全量快照对齐」；语料构建增量跳过未变文档。
- 任一步失败即停并输出已完成步骤与失败原因；修复后直接重跑 `apply` 即可从断点续上。
- 不提供自动回滚：建课 ledger 保留在 `logs/course-pipeline/`，需要回滚时使用
  `tools/ops/batch-ops.py rollback --ledger <path>`（MySQL 导入的图谱记录按 ID 幂等 upsert，不产生副本）。

## 真库新课程演练

`python tools/ops/d04-pipeline-new-course-drill.py`

- 由 DS202 课程源深拷贝派生临时课程（全新课程代码 / 数据包名 / ID 区间），临时产物写在系统临时 `root`，不污染仓库 fixtures；
- 真栈依次执行 `plan`（PLAN_READY）→ `apply`（APPLY_OK）→ 独立 `verify`（VERIFY_OK），核对 MySQL 计数、Neo4j/引擎节点边数与语料 lifecycle；
- 结束自动清理临时课程、课程定义、MySQL 关联行、Neo4j 节点、引擎 RAG 文档/索引，并复核零残留；
- 报告落 `logs/d04-pipeline-new-course-drill.json`。`--keep` 仅用于排障时保留现场。