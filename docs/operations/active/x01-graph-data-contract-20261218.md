# X-01 图谱候选/审核/版本数据契约与迁移草案（Phase A，2026-12-18）

- 状态：**Phase B 第一版完成（X-01-1/2/3/4 已交付；V85 已由 Flyway 应用；第3章影子包报告已产出并完成发布/回滚演练）**。承接 `x01-graph-pipeline-gap-20261218.md` 的缺口审计。
- 原则：复用现有 `tools/course` 数据包与 `pipeline plan → apply → verify`、`/api/v1/graph/ingest` 同步链路，不另起第二套图谱管线；未审核候选只进隔离区；发布版本可追溯、可回滚；所有候选必须有原文证据。

## 1. 现有表与边界

- 现有生产表：`knowledge_points`、`knowledge_point_relations`、`chapter_knowledge_points`、`question_knowledge_points`、`knowledge_point_resources`（V1/V62/V63）。
- 现有写入路径：课程数据包（`tools/course`）→ MySQL → Neo4j / EngineHub `/api/v1/graph/ingest` 快照覆盖。
- 缺口：没有候选隔离表、provenance（章节/chunk/原文片段/抽取器/prompt 版本）、审核状态、语义版本与回滚记录。

## 2. 迁移（V85 文件已落盘，重启后端由 Flyway 应用）

> 仅定义最小字段；具体索引/约束在实施评审确认后补 SQL，先走迁移评审再执行。

### 2.1 `knowledge_graph_versions`（图谱发布版本）

| 字段 | 类型 | 约束/说明 |
| --- | --- | --- |
| `id` | BIGINT PK | 自增 |
| `course_id` | BIGINT NOT NULL | 课程 |
| `version_no` | INT NOT NULL | 课程内递增版本号；`UNIQUE(course_id, version_no)` |
| `status` | VARCHAR(16) NOT NULL | `DRAFT/PUBLISHED/SUPERSEDED/ROLLED_BACK` |
| `source_batch_id` | BIGINT NULL | 来源候选批次 |
| `manifest_json` | JSON NOT NULL | 数据包摘要（节点/关系计数、包路径/哈希、输入指纹） |
| `node_count` / `relation_count` | INT NOT NULL DEFAULT 0 | 发布后计数快照 |
| `created_by` | BIGINT NULL | 操作人（教师/管理员） |
| `published_at` | DATETIME NULL | 发布时间 |
| `rolled_back_from` | BIGINT NULL | 回滚目标版本 ID（审计用） |
| `note` | VARCHAR(512) NULL | 备注 |

- 生产写入只允许来自 `PUBLISHED` 版本对应的已审核候选/数据包；历史版本不物理删除。

### 2.2 `knowledge_graph_candidate_batches`（候选批次）

| 字段 | 类型 | 约束/说明 |
| --- | --- | --- |
| `id` | BIGINT PK | 自增 |
| `course_id` | BIGINT NOT NULL | 课程 |
| `batch_key` | VARCHAR(128) NOT NULL | 固定输入指纹/批次标识，`UNIQUE(course_id, batch_key)`；重复运行幂等 |
| `input_manifest_json` | JSON NOT NULL | 冻结输入：文档 ID、章节 ID、原文哈希、chunk 切分版本 |
| `extractor` | VARCHAR(32) NOT NULL | `manual/ipa/irem/llm_snapshot` 等 |
| `model_name` / `prompt_version` | VARCHAR(128) NULL | 抽取模型与提示词版本（可空仅限人工/快照） |
| `status` | VARCHAR(16) NOT NULL | `CREATED/REVIEWING/APPROVED/REJECTED/PUBLISHED` |
| `created_by` / `created_at` | BIGINT / DATETIME | 创建信息 |

### 2.3 `knowledge_graph_candidates`（候选隔离区）

| 字段 | 类型 | 约束/说明 |
| --- | --- | --- |
| `id` | BIGINT PK | 自增 |
| `batch_id` / `course_id` | BIGINT NOT NULL | 归属批次/课程 |
| `entity_type` | VARCHAR(16) NOT NULL | `POINT` / `RELATION` |
| `candidate_key` | VARCHAR(255) NOT NULL | 批次内稳定键；唯一 `(batch_id, candidate_key)` |
| `payload_json` | JSON NOT NULL | 名称/类型/描述或三元组（source/relationType/target） |
| `source_refs_json` | JSON NOT NULL | **至少 1 条** `{documentId, chapterId?, chunkId?, quote}`；`quote` 必须能在冻结原文中按规范化子串命中 |
| `extractor` | VARCHAR(32) NOT NULL | 来源抽取器 |
| `model_name` / `prompt_version` | VARCHAR(128) NULL | 模型/prompt 版本 |
| `confidence` | DECIMAL(5,4) NULL | 抽取置信度；人工/快照可为空，不伪装模型分数 |
| `dedup_key` | VARCHAR(255) NOT NULL | 规范化去重键（点：归一化名称；关系：归一化三元组） |
| `merge_of` | BIGINT NULL | 合并指向既有候选/生产点（可空） |
| `review_status` | VARCHAR(16) NOT NULL DEFAULT 'PENDING' | `PENDING/APPROVED/REJECTED/MERGED` |
| `reviewed_by` / `reviewed_at` / `review_note` | BIGINT / DATETIME / VARCHAR(512) | 审核审计字段；通过必须有 `reviewed_by` 与 `reviewed_at` |
| `created_at` | DATETIME NOT NULL | 创建时间 |

## 3. 证据与审核硬规则

1. **证据 100%**：进入 `PENDING` 前校验 `source_refs_json` 非空且每条 `quote` 能在冻结文本中找到；无证据候选拒绝入库或标 `REJECTED` 并在批报告计数，不得送审。
2. **隔离写入**：抽取/生成只写 `knowledge_graph_candidates`（或隔离 JSON 包），不改 `knowledge_points`/`knowledge_point_relations`/Neo4j。
3. **审核状态机**：`PENDING → APPROVED | REJECTED | MERGED`；`APPROVED` 候选才可被发布批次引用；审核人/时间/备注必填（拒绝/合并需备注）。
4. **去重/消歧**：按 `dedup_key` 出重复组；`MERGED` 记录 `merge_of`，发布时只取合并后的代表候选，保留映射可追溯。
5. **发布门禁**：发布前校验：批次 `APPROVED`；所有引用候选非 `REJECTED` 且证据可复验；与现生产图差异清单已生成；`manifest_json` 写入输入哈希与包哈希；发布后跑 MySQL→Neo4j→EngineHub 计数一致性校验（复用既有 `courseGraphConsistency` 入口）。
6. **回滚口径**：不删版本；以目标历史版本的 manifest/数据包重新执行既有 `plan → apply → verify`，生成新版本号并记 `rolled_back_from=目标版本`；回滚前后记录计数与访问检查。发布/回滚均要求可复跑命令。

## 4. 单章影子运行输入与批次方案（待实施）

- 试点课程：4178《计算机网络》；建议先选择第 3/4 章（关系密度高、已有标注/题库可对照）。
- 冻结输入：`input_manifest_json` 记录文档 ID、章节范围、原文哈希、chunk 版本；重复运行同一 `batch_key` 幂等。
- 产物：候选包（点/关系 JSONL 或候选表行）+ 校验报告（证据命中率、重复组、与现生产图差异）+ 教师抽检记录；**本轮不生成生产图变更**。
- 评估指标：候选知识点 precision/recall、关系类型准确率、原文证据命中率、重复率、与现网图谱冲突/新增清单；由教师抽检签字后决定是否进入发布。

## 5. Phase B 实施拆解

| 任务 | 交付 | 验收 |
| --- | --- | --- |
| X-01-1 候选取证与校验 CLI | 在 `tools/course` 增加/扩展候选包校验与冻结输入指纹（不写生产表） | 无证据候选全部被拒；重复运行同 batch_key 幂等；单测覆盖 |
| X-01-2 迁移与状态机 | V85 三表 + Mapper/Service/Controller 审核接口（只读写候选表） | 审核状态流转、权限、证据复验单测；未审核不可发布 |
| X-01-3 发布/回滚 | 发布批次→既有数据包/plan/apply/verify；版本 manifest；回滚演练 | 发布写版本与计数；回滚可复现且一致性校验通过 |
| X-01-4 单章影子报告 | 1–2 章候选包、教师审核记录、precision/recall/证据命中率/重复率报告 | 报告含可复跑命令与人工抽检记录；不宣称 IREM/自动构建达标 |

## 6. 待项目主/教师确认

- 先选哪一章作为影子输入（建议第 3 章数据链路层或第 4 章网络层）；
- `source_refs` 以 `chunkId+quote` 还是 `chapterId+quote` 为主键粒度；
- 审核入口放教师端哪个既有页面/接口（不新增独立扩展页）；
- V85 字段命名与是否需要在 `knowledge_points` 上增加 `origin_version_id` 以便反查首次发布版本。

## 7. 当前边界

- V85 迁移文件、实体/Mapper、`KnowledgeGraphGovernanceServiceImpl` 与 `/knowledge/graph-candidates` 审核接口已落地：审核链路只读写隔离表与批次/候选表，不写生产图与 Neo4j；生产图写入仅由 X-01-3 发布/回滚在证据复验与版本记录后执行。
- X-01-2 验收：定向测试 `KnowledgeGraphGovernanceServiceImplTest`（9 例）+ `DemoSeedMigrationIsolationTest`（6 例）通过；证据为空/引文为空/候选键重复均拒收；同课程 `batch_key` 导入幂等；审核状态 `PENDING→APPROVED/REJECTED/MERGED`，拒绝与合并需备注、合并需 `mergeOf`；仅课程负责人/管理员可读写。
- X-01-3 验收：新增 `KnowledgeGraphVersionServiceImpl` 与 `KnowledgeGraphSnapshotRepository`，发布前置校验批次 `APPROVED`、候选无 `PENDING`、非拒绝候选引文在冻结原文（按 `inputManifest.frozenTextPath` 读取并校验 SHA-256，无越界路径）中逐条命中；批准候选按课程范围 upsert，随后调用 `knowledgeGraphService.ingest(courseId)` 并要求 `code=200`；发布/回滚均记录完整节点/关系快照清单。回滚不删除历史版本：恢复目标快照、对仍被题目/章节/资源/子节点引用的待删节点显式 409 拒绝，生成新版本并记录 `rolled_back_from`。
- X-01-3 实测（2026-12-18，真实 4178 课程）：Flyway `V85` success=1，三表存在；对第 3 章影子包 35 候选（11 点 + 24 关系）经 HTTP 导入、全部审核 APPROVED、发布为 v1（563 点/2094 关系，`sync.code=200`），回滚生成 v2（`rolledBackFrom=1`，563/2094），v1 保留为 SUPERSEDED，批次状态 PUBLISHED；EngineHub `/api/v1/graph/course/4178` 同步为 563 nodes / 2094 edges；MySQL 发布前后计数一致。日志：`logs/test-runs/20261218-x01-3-e2e.log`；定向单测 `KnowledgeGraphVersionServiceImplTest` 6 例通过。
- X-01-4 验收：新增 `graph_candidates.py report` 子命令（单章证据/重复/基线 precision·recall）及 3 例测试，`tools/tests/test_graph_candidates.py` 9 passed；产出 `x01-shadow-report-4178-ch3-v1-20261218.json` 与 `x01-spotcheck-4178-ch3-v1-20261218.md`（35 条自动证据 PASS、演练 APPROVED、人工抽检栏留空）；报告见 `x01-shadow-run-4178-ch3-20261218.md` §5。人工逐条抽检签字与 IPA/IREM/LLM 真实抽取器对比不在本轮范围，不得宣称已达成。
- X-01 Phase A/B 第一版收口；结题后增强项：接入真实抽取器、教师人工抽检签字、将审核入口落到教师端既有图谱页面（不新增独立扩展页）、评估是否给 `knowledge_points` 增加 `origin_version_id`。