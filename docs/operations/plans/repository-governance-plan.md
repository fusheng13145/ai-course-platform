# 项目治理方案（文档 / 脚本 / 配置 / 数据）

> 版本：v1.0（2026-12-17）  
> 状态：**已批准并执行完成（2026-12-17）**。执行后进一步收敛：历史证据目录与 `backup-drill` 已清理；`logs/` 仅保留运行中 4 个日志；`data/backups/` 仅保留 `current-20261217.sql.gz` 一份当前快照；旧命令文本已全部替换。  
> 口径：以当前生产数据库（MySQL 3306）、Neo4j（7687）、教材《计算机网络》谢希仁第 8 版和仓库实测为准。

---

## 1. 治理目标

一句话：**把“运行真相、交付真相、说明文字”收敛成三套单一来源，清除重复、过期和一次性产物，且不破坏现有启动、测试和结题材料。**

四条原则：

1. **代码与运行事实优先**：文档、脚本、数据集的数字必须能由命令或数据库复现；过期口径要么更新，要么标注“历史归档”，不留模糊状态。
2. **一件事只有一个落点**：主文档、证据、工具、静态数据、运行期数据、配置模板各归其位；禁止同一内容在多个目录各存一份。
3. **先建清单与基线，再处置**：每类资产先登记“谁维护、谁引用、何时失效、如何验证”，再决定保留、合并、归档或删除。
4. **可回滚、可验证**：任何删除/移动都配套检查命令与回退路线；不打印密钥，不修改生产库，不动只读蓝本和泛知助教。

---

## 2. 现状盘点（2026-12-17 实测）

### 2.1 仓库总览

| 范围 | 已跟踪文件数 / 现状 | 主要问题 |
| --- | ---: | --- |
| 全仓 | 2385 | — |
| backend | 1492 | 代码为主，配置较集中 |
| frontend | 548 | 配置较集中 |
| ai-engine | 108 | 代码 + 运行数据混放（`ai-engine/data`） |
| scripts | 106 | 顶层 47 个混合文件（py/sh/mjs/json/sql 混放），另有 `scripts/legacy`、`tools/db/legacy`、`tools/tests` 等 8 个子目录 |
| tools | 48 | 工具代码、数据集、基线、评分表、结果文件混在 `tools/evaluation`、`tools/calibration`、`tools/course`、`tools/ci` |
| docs | 47 | 根目录 13 个 md（README + 12 主文档），`docs/operations` 33 个文件（calibration 批次证据 + graduation 草稿 + backup-drill） |
| demo-data | 16 | 旧图谱快照（CN 4178 旧口径 + DS 4343）仍被测试/脚本引用 |
| deploy | 13 | Compose 51KB + monitoring 配置；本机不用 Docker，未在目标环境实跑 |

### 2.2 文档域

- `docs/README.md` 声称“只保留 12 份主文档（含本页）”，但实际根目录有 **13 个 md**（README + 00–12 共 12 份主文档），且 `docs/operations/` 还有 **33 个文件**（含 21 个左右校准批次 md、9 个结题初稿、3 个备份演练原始记录）。
- 主要问题：
  1. **状态多写**：K-01/K-02/K-03/K-05 同时在 `当前状态与待办.md`、`docs/operations/calibration/*`、`docs/operations/active/graduation/*` 里重复描述，旧数字（如 `564/2095/385`）仍出现在 `dataset-4178/README.md`、质量报告、裁决清单与初稿中，与生产 `563/2094/384` 冲突。
  2. **一次性批次文档堆积**：`sc03c/sc05b/sc05c/sc06/sc08/sc09/sc10`、`d04`、`n12`、`audit-pointcut` 等日期型证据未清理，结论没有全部沉淀到唯一来源。
  3. **索引与事实不一致**：README 主文档数量口径错误；`docs/operations/` 缺少总索引与“是否仍有效”的状态标记。
  4. **目录职责漂移**：`operations/` 同时承担“冻结证据、结题草稿、待办模板”三种角色，不利于判断过期。

### 2.3 脚本与工具域

- `scripts/` 顶层 **47 个文件**，混合了：
  - 核心入口：`start-all.py`（`start.bat` 依赖）、`batch-ops.py`、`run-backend-for-e2e.py`、`audit-stats.py`、`check-*` 系列；
  - 一次性/低频脚本：`acceptance_check.py`、`analyze_slow_sql.py`、`audit-orphan-endpoints.py`、`backfill_question_kp.py`、`extract-relations.py`、`migrate-unescape-html.py`、`org_mapping_inventory.py`、`seed-demo-resources.py`、`seed_data_templates.py`、`startup_readiness.py` 等；
  - 静态数据/基线混入脚本目录：`contract-snapshot.json`、`refactor-baseline.json`、`rag_corpus.json`、`rag_corpus_4178_textbook.json`（1.24MB）。
- 重复与历史债：
  - `scripts/legacy/` 3 个旧脚本（`generate-cn-showcase-seed.py`、`generate-seed-data.py`、`migrate-uploads.py`）仍留在仓库；
  - `tools/db/legacy/seed-network-demo-20261210.sql` 仍包含已下线的 `7203` 遗留小节种子，重新执行有复活风险；
  - `tools/tests/` 28 个测试文件直接绑定旧路径与旧口径（`test_knowledge_graph_demo_data.py` 仍断言 `564/2095/385`）；
  - `tools/calibration` 中 `kg-ipa-candidates-4178.json`、`irem-relations-candidates-4178.json`、`mock_llm.py`、`smoke.py` 等已无外部引用；
  - `tools/evaluation/results/` 存在 5 个已忽略的运行结果文件，尚未决定保留或清理。

### 2.4 配置域

- `.env` 共 **80 个键**，`.env.example` 共 **79 个键**，两者差异明显：
  - 仅 `.env` 有（未在模板登记）：`MINIO_ACCESS_KEY`、`MINIO_SECRET_KEY`、`AICOURSE_DATA_DIR`、`MINIO_DATA_DIR`、`EMBEDDING_PROVIDER/MODEL/DIMENSIONS/API_BASE/API_KEY/BATCH_SIZE/TIMEOUT`、`OLLAMA_API_URL`、`OLLAMA_MODEL`、`MODEL`、`AICOURSE_ENGINE_DATA_DIR`、`RAG_CHUNK_SIZE`、`RAG_CHUNK_OVERLAP` 等 18 个；
  - 仅 `.env.example` 有：`FILE_SCAN_*`、`CORS_ALLOWED_ORIGINS`、`ENGINE_HUB_*`、`DG_RAG_BASE_URL`、`DG_INTERNAL_AUTH_MODE`、`INTERNAL_API_KEY`、`DG_RATE_LIMIT_PER_MINUTE`、`DG_MAX_UPLOAD_BYTES`、`DG_EMBED_BATCH`、`DG_KG_SYNC` 等 17 个。
- `MYSQL_APP_PASSWORD` 在 `.env` 中为空，`tools/ops/start-all.py` 回落到 `MYSQL_ROOT_PASSWORD`（本机可用，但语义不清，且 `MYSQL_ROOT_PASSWORD` 仅 4 位，属于 B-01 遗留安全项）。
- `deploy/secrets/` 有 2 个本地密钥文件（`actuator_basic_password`、`alertmanager_smtp_password`），已被忽略规则排除，不得入库或打印。
- IntelliJ 曾用 JDK 25 启动、且不读 `.env` 导致 `aicourse_app` 认证失败；项目要求 JDK 21（本地 `.idea/misc.xml` 已调整，但需形成团队可复用的本地启动说明）。
- `backend/src/main/resources/application.yaml` 约 35KB，注释与配置混排、历史开关较多，需要按段落建立“当前有效 / 已废弃”清单。

### 2.5 数据域

- **运行期数据**（被 `.gitignore` 的 `/data/` 整体忽略）：
  - `data/aicourse-platform` 约 48.7MB；
  - `data/backups` 约 102.9MB，11 个 SQL/JSON 备份（含 2 份约 19MB 的 `pre_textbook_*` 整库备份，以及历史清理备份、归档 zip）；
  - `logs/` 约 1.1MB（8 个运行日志/冒烟日志）。
- **已跟踪静态数据**：
  - `demo-data/` 16 个文件：CN 4178 旧快照（564 点 / 2095 关系 / 385 挂接）与 DS 4343 快照；CN 快照已另有 `data/backups/archive/demo-data-computer-network-4178-20261217.zip` 归档；
  - `tools/evaluation/datasets/4178/` 仍按旧快照口径（entities 564 / relations 2095 / chapter-points 385），与生产（563 / 2094 / 384）不一致；
  - `tools/evaluation/qa-set*.json` 存在 `qa-set.json`、`qa-set-4178-100.json`、`qa-set-4178-extra90.json` 多个版本，需明确“唯一评测集”；
  - 两种 RAG 语料文件 `tools/db/data/rag_corpus.json`（15KB）与 `tools/db/data/rag_corpus_4178_textbook.json`（1.24MB），需确认前者是否仍被任何路径使用。
- **口径冲突**：`tools/evaluation/verify-delivery-pack.py` 仍按旧快照数值做断言，`tools/evaluation/datasets/4178`、质量报告、裁决清单均需以生产图和教材重导出。

---

## 3. 目标结构（Single Source of Truth）

不新增任意顶级目录，全部在现有一级 allowlist（`backend/frontend/ai-engine/deploy/docs/tools` 等）内收敛：

```text
ai-course-platform/
├─ AGENTS.md / README.md / LICENSE / .env.example / start.bat
├─ backend/                 # Java 后端（配置独立）
├─ frontend/                # Vue 前端
├─ ai-engine/               # Python 引擎（运行数据与代码分离）
├─ deploy/                  # Compose / monitoring / 生产模板（明确“未实跑”状态）
├─ docs/
│  ├─ README.md + 12 份主文档（修正主文档计数口径）
│  └─ operations/
│     ├─ README.md          # 证据/草稿总索引：用途、负责人、有效期、是否冻结
│     ├─ plans/             # 治理方案与阶段计划（本文件）
│     ├─ active/            # 仍在使用的 K-01 模板、K-04 结题草稿（带状态头）
│     └─ evidence/          # 必须长期保留的可复现原始证据（带校验与引用）
├─ tools/
│  ├─ ci/                   # 结构、契约、重构、文档事实守卫
│  ├─ ops/                  # start-all / 备份 / 还原 / 初始化账号 / 密钥生成
│  ├─ db/                   # 教材对齐 SQL、迁移/seed 脚本文档、rollback
│  ├─ e2e/                  # 端到端与安全验证
│  ├─ evaluation/
│  │  ├─ scripts/           # build-dataset / retrieve / kpi-summary / verify
│  │  ├─ datasets/4178/     # 与生产一致的评测数据集
│  │  ├─ baselines/         # 基线
│  │  └─ README.md
│  ├─ calibration/          # 校准工具与固定样本（数据与脚本分目录）
│  ├─ course/               # 课程包流水线
│  └─ tests/                # 原 tools/tests 迁移后的 Python 工具测试
└─ data/                    # 仅运行期数据（保持 gitignore：runtime/backups/logs/archive）
```

关键迁移结论：

- **删除 `scripts/` 一级目录**（迁移到 `tools/ops|db|e2e|tests`），`start.bat`、文档命令、测试中的路径同步更新；`check-structure.py` 的 `scripts` allowlist 条目同步移除。
- **`demo-data/` 退出跟踪**：CN 4178 旧快照已归档 zip；DS 4343 快照若确为测试/课程流水线所需，抽取最小 fixture 到 `tools/tests/fixtures/`，其余连同目录退出跟踪（移除 allowlist）。
- **`tools/evaluation` 内代码/数据/产物分离**：脚本进 `scripts/`，数据集进 `datasets/`，运行结果继续放被忽略的 `results/`（或统一到 `data/backups` 外的忽略目录），`verify-delivery-pack.py` 只读数据集并做全新数值校验。
- **`docs/operations` 分层**：把“长期有效证据/当前草稿”与“已结案的一次性批次记录”分开；一次性记录结论并入 `当前状态与待办`/`历史与决策台账` 后删除，原文靠 Git 历史追溯。

---

## 4. 分批实施路线

> 每批独立提交、独立验证；任何批次开始前先备份生产库与 Neo4j（或确认无写入）。

### Phase 0：冻结与资产清单（只读，不改文件）

1. 建立全量资产清单：对 `docs/`、`scripts/`、`tools/`、`demo-data/`、`deploy/`、根目录配置文件逐项登记：路径、类型、被引用位置、消费者（测试/启动器/文档）、状态（有效/候选退役/归档）、最后验证日期、处置建议。
2. 固化基线数字：
   - 生产库：4178 = 10 章节 / 563 知识点 / 2094 关系 / 384 挂接；教材 `textbook_chapters` = 9 章 / 514073 字；
   - 仓库：`git ls-files` 2385；`scripts/` 106；`tools/` 48；`docs/` 47；`demo-data/` 16；
   - 备份：`data/backups` 102.9MB / 11 文件；`logs/` 1.1MB。
3. 产出决策表：每项标记 **保留 / 合并 / 归档 / 删除 / 暂缓**，无消费者且无证据价值的文件先打“候选退役”。

**出口条件**：清单覆盖率 100%，每项有处置结论；本阶段不移动、不删除。

### Phase 1：数据与口径对齐（最优先）

1. **以生产库 + 教材为唯一权威**：
   - 重新导出 `tools/evaluation/datasets/4178/`（entities 563、relations 2094、chapter-points 384、chapters 10、qa-pairs 保持 100 并标明 AI 预填/待复核），同步更新 `quality-report.md` 与 `verify-delivery-pack.py` 期望值；
   - 重新生成基于生产图的 `docs/operations/active/kg-adjudication-4178.md`（或迁移后对应路径）及质量报告；
   - 核对 `rag_corpus_4178_textbook.json` 与教材主表 9 章 / 514073 字一致。
2. **旧快照下线**：
   - 确认 `demo-data/knowledge-graph/computer-network-4178` 归档 zip 校验通过后，迁移/删除其 Git 跟踪；更新/移除 `tools/tests/test_knowledge_graph_demo_data.py` 中对旧数值的断言（改为读 `tools/tests/fixtures` 或校验生产导出，不钉死过期数字）；
   - 处理 DS 4343：确认 `tools/course` 或测试是否真实消费，保留最小 fixture 到 `tools/tests/fixtures/`，否则一并归档。
3. **清理历史 seed 风险**：将 `tools/db/legacy/seed-network-demo-20261210.sql`（含已下线的 7203 小节）标记归档或移出可执行入口，防止重新 seed 复活旧数据；`cleanup-non-network-20261210.sql` 同样归入历史，不再作为活跃脚本。
4. **数据保留策略**：
   - `data/backups`：保留最近 2 份整库备份 + 本次归档 zip；更早备份经确认后压缩/迁出，不直接盲删；
   - `logs/`：保留最近 7 天或最近一次启动/冒烟，旧的清理；
   - `tools/evaluation/results/` 的忽略文件：需要复现的保留，其余删除重建；
   - `ai-engine/data/document_graph` 等运行数据确认在忽略规则内，不纳入版本库。

**出口条件**：仓库内所有引用 4178 图谱数字的文档/数据集/校验脚本统一为 `563/2094/384`（历史归档段落显式带“旧口径”标注）；`verify-delivery-pack.py` PASS。

### Phase 2：文档收敛

1. 修正 `docs/README.md`：明确主文档数量（当前实为 README + 12 份主文档 = 13 个 md 文件，统一表述）、目录树与“唯一来源”索引。
2. 新增 `docs/operations/README.md`，将 33 个文件分三类：
   - `active/`：K-01 评分表/问卷模板、K-04 结题初稿等仍在用的材料（每份顶部加状态、负责人、截止日期）；
   - `evidence/`：必须保留的原始证据（少量可复现、带校验）；
   - 已结案批次记录：结论并入 `当前状态与待办.md` / `历史与决策台账.md` 后删除，提交信息注明合并去向。
3. 清理重复状态：`当前状态与待办.md` 仍是唯一滚动表；`docs/operations/*` 不再复写完整待办表，只保留证据与产物链接。
4. 统一旧数字：所有仍有效的结题初稿/报告草稿改用生产新口径；历史对比必须明确写“旧快照口径（已归档）”。

**出口条件**：`docs/` 根目录不新增一次性文件；`docs/operations/README.md` 覆盖全部文件；`rg` 检索旧数字 `564/2095/385` 仅存在于明确历史归档说明或已归档文件中。

### Phase 3：脚本与工具目录重组

1. **迁移映射**（按批次，先加兼容/更新引用，再删旧路径）：
   - `tools/ops/start-all.py`、`start-engines.py`、`startup_readiness.py`、`run-backend-for-e2e.py`、`restore-mysql.sh`、`init-app-db-user.sh`、`generate-secrets.py`、`ops/mysql-backup.sh`、`build_images.sh`、`fix-volume-owner.sh` → `tools/ops/`；
   - `k05-textbook/*`、`sql/legacy`、`seed-*.py`、`backfill_question_kp.py`、`migrate-unescape-html.py`、`extract-kg.py`、`extract-relations.py`、`sync-kg-to-python.py`、`ingest-textbook-deepgraph.py`、`build-rag-corpus-textbook.py`、`knowledge-graph-demo-data.py` → `tools/db/`（或与课程构建相关的进 `tools/course/`）；
   - `e2e/`、`verify-deepgraph-*.py`、`acceptance_check.py`、`check-https-ws-config.py` → `tools/e2e/`；
   - `audit-*.py/mjs`、`check-*.py`、`probe-llm-chain.py`、`ai-trace-query.py`、`analyze_slow_sql.py`、`org_mapping_inventory.py` → `tools/ci/` 或 `tools/ops/` 按用途归位；
   - `tools/tests/` → `tools/tests/`，同步 pytest 命令与测试内相对路径；
   - 静态 JSON（`contract-snapshot.json`、`refactor-baseline.json`、`rag_corpus*.json`）从 `scripts/` 移到对应工具的数据目录（如 `tools/ci/data/`、`tools/db/data/` 或 `tools/evaluation/datasets/`），不再混在可执行脚本旁。
2. **退役清单先归档后删除**：
   - `scripts/legacy/` 3 个脚本：确认无调用后移入归档或删除（依赖 Git 历史）；
   - 0 引用/仅自引用的脚本：`startup_readiness.py`、`mock_llm.py`、`smoke.py`、候选 JSON 等，逐个核实消费者后退役，不按“名字像旧文件”直接删；
   - `tools/calibration` 中无引用的候选 JSON 与临时脚本同步清理。
3. **薄入口**：`start.bat` 只调用 `python tools/ops/start-all.py`；保留必要兼容 shim 仅一个版本周期。
4. 同步更新 `AGENTS.md`、`docs/部署文档.md`、`docs/测试文档.md`、`docs/development` 相关命令与 `tools/ci/check-structure.py` allowlist（移除 `scripts` 与 `demo-data`）。

**出口条件**：`git ls-files scripts` 为 0 或仅剩兼容薄壳；`tools/` 内不再混放未登记的数据/结果；所有测试命令在新路径下通过。

### Phase 4：配置与环境变量清洗

1. **建立唯一键表**：从代码引用（`start-all.py`、`application.yaml`、`application-prod.yml`、`deploy/`、前端 Vite/Playwright）生成键名清单，合并 `.env.example` 为全集；`.env` 只作为本地实例值，不入库。
2. **消除别名与空洞**：
   - 明确 `MINIO_ACCESS_KEY/SECRET_KEY` 与 `MINIO_ROOT_USER/PASSWORD` 的主从关系（保留一套权威名，旧名在 start-all 兼容解析并标 deprecated）；
   - 对齐 `MYSQL_APP_PASSWORD` 空值语义（明确“留空回落 root”或补齐独立 app 口令，不让读者猜）；
   - 处理 `.env` 独有旧键（如 `OLLAMA_API_URL/MODEL` 与当前 `AI_PROVIDER`/`EMBEDDING_*` 重叠）和 `.env.example` 独有键（`DG_*`、`FILE_SCAN_*`、`CORS_*`）。
3. **自动守卫**：升级 `check-required-env.py`，校验 `.env.example` 与代码引用键的双向差异（缺键/幽灵键/重复别名），并在 `tools/tests`（迁移后 `tools/tests`）加测试锁住。
4. **IDE 本地启动说明**：在 `docs/部署文档.md` 增加“IDEA 运行配置”小节：JDK 21、加载 `.env` 或使用 `start.bat backend`、`SPRING_DATASOURCE_USERNAME/PASSWORD` 来源、本地 profile 与 `COOKIE_SECURE=false`；不把口令写进 `.idea` 或任何入库文件。
5. `deploy/env.production.template` 与 `.env.example` 的键差异形成对照表，标注“生产必填/本地默认/已废弃”。

**出口条件**：键差异审计 0 未解释项；`check-required-env` 与新增守卫测试通过；`.env`/`deploy/secrets` 仍被忽略且未被打印。

### Phase 5：运行期数据与产物收尾

1. 执行 Phase 1 数据保留策略：清理旧备份、旧日志、忽略结果文件（先列表确认，再删或归档）。
2. 清理仓库未跟踪噪声（`.pytest_cache`、`__pycache__`、临时日志、`ai-engine/.venv` 不提交）。
3. 复核 `deploy/`：Compose/monitoring 保留为“目标环境部署资产”，并在 `deploy/README.md` 明确本机未实跑、不得宣称已验证；`deploy/secrets` 只保留 `.gitkeep` 入库，实际密钥文件保持本地。
4. 复核 `ai-engine/data/document_graph` 与教材语料索引是否被错误跟踪（确认 `.gitignore` 覆盖）。

**出口条件**：仓库 `git status` 干净；无 `*.log`、无临时结果文件被跟踪；备份保留数量符合策略并可复现。

### Phase 6：守卫固化与最终验收

1. 收紧 `tools/ci/check-structure.py`：删除 `scripts`、`demo-data` allowlist 例外；新增目录规则（工具/数据/证据分界）并配阳性/阴性对照测试。
2. 新增或增强守卫：
   - 文档索引/主文档计数校验；
   - `tools/evaluation/datasets/4178` 与生产图谱导出一致性校验（用可重跑脚本，不在文档手抄大表）；
   - `.env.example` 与代码引用键一致性；
   - 启动入口路径存在性（`start.bat` → `tools/ops/start-all.py`）。
3. 全量验证（按改动面全部执行后记录读数）：
   - `python -m pytest tools/tests -q`（原 tools/tests）
   - `python -m pytest ai-engine/tests -q`
   - `cd backend && mvn -B -o clean verify -DskipITs`
   - `cd frontend && npm run lint && npm run typecheck && npm run test && npm run build`
   - `python tools/ci/check-structure.py --verbose`
   - `python tools/ops/audit-stats.py --check-docs`
   - `python tools/evaluation/verify-delivery-pack.py`
4. 每个 Phase 单独本地提交（不推送、不建 PR），提交信息注明“治理批次 + 范围 + 回退点”。

---

## 5. 风险与回滚

| 风险 | 控制措施 |
| --- | --- |
| 移动脚本/测试导致启动或守卫失效 | 每批先更新引用与测试，跑完相关 pytest/lint/build 再删旧路径；保留一个版本的薄 shim |
| 旧数据/旧文档被误删导致结题材料缺失 | Phase 0 资产清单 + 备份；删除前检查是否被结题草稿/评分表/测试引用；依赖 Git 历史可恢复 |
| 数据集重导出改变验证口径 | 先备份旧 dataset 到 `data/backups/archive/`，新旧差异写入证据文档；`verify-delivery-pack` 更新后期望值需可重算 |
| `.env`/密钥泄露 | 只读键名、不打印值；不把口令写入 `.idea`、文档、提交信息 |
| 生产库/Neo4j 被误改 | 本方案不改生产数据；如需重建/重导入，先整库备份并演练回滚 |
| `docs/operations` 清理误删长期证据 | 只删除“结论已并入主文档且 Git 可追溯”的一次性记录；K-01/K-04 活跃材料保留并标状态 |
| 本机 Docker 未验证部分被误宣称 | `deploy/` 明确标注“目标环境未实跑”，验收只引用本地命令读数 |

---

## 6. 需要你拍板的 5 个决策点

1. **旧批次证据文档**：是否同意“结论并入 `当前状态与待办` / `历史与决策台账` 后，删除 `docs/operations/calibration` 中已结案的一次性 md（靠 Git 历史追溯）”？推荐：同意，只保留 K-01 模板、K-04 活跃草稿与少量可复现证据。
2. **`demo-data/` 处置**：CN 4178 旧快照已归档 zip，是否同意在测试迁移后让整个 `demo-data/` 退出 Git 跟踪？DS 4343 若测试需要，抽最小 fixture 到 `tools/tests/fixtures/`。推荐：同意。
3. **`scripts/` → `tools/` 迁移**：是否同意彻底迁移并删除 `scripts/` 一级目录（同步改 `start.bat`、测试命令、文档与 allowlist）？推荐：同意，分 3 个提交小步迁移。
4. **运行期备份保留**：`data/backups` 现有约 102.9MB/11 文件，是否同意只保留最近 2 份整库备份 + 本次归档 zip，其余压缩迁出或删除？推荐：同意（需你确认后我再动 `data/backups`）。
5. **K-01 / K-04 活跃材料位置**：是否同意迁入 `docs/operations/active/` 并在 `docs/operations/README.md` 建索引？推荐：同意，结题后统一归档。

---

## 7. 建议执行顺序与产出

| 顺序 | 批次 | 主要产出 | 预计改动面 |
| --- | --- | --- | --- |
| 1 | Phase 0 清单 | `docs/operations/plans/asset-inventory.csv` + 处置结论 | 只读新增文档 |
| 2 | Phase 1 数据口径 | 新 dataset-4178、质量报告、`verify-delivery-pack` 更新 | tools/evaluation + docs/evidence + tests |
| 3 | Phase 2 文档收敛 | `docs/README.md`、`docs/operations/README.md`、清理重复状态 | docs |
| 4 | Phase 3 脚本迁移 | `tools/` 目录重组、`scripts/` 退役、测试路径更新 | scripts/tools/start.bat/AGENTS/docs |
| 5 | Phase 4 配置清洗 | `.env.example` 全集、`check-required-env` 守卫、IDEA 启动说明 | `.env.example`、scripts/tools、docs |
| 6 | Phase 5/6 收尾 | 备份/日志/产物清理、守卫收紧、全量验证 | 全仓 |

> 本方案批准后，从 Phase 0 开始逐批执行并回写唯一状态表；未获授权前不删除任何现有文件、不改动生产数据库与备份。