# X-06-5 AI 场景质量/成本阈值与路由对照（2026-12-18）

- 对应专项：X-06 LLM 工程可靠性与可观测
- 本轮范围：场景阈值表/接口 + 真实读数超阈值可发现 + X-03 模型切换对照口径。
- 结论先行：**第一版已落地**；`ai_scene_thresholds` 配置 7 个关键场景，`GET /api/admin/statistics/ai-thresholds` 按真实调用日志评估并返回 BREACH 明细；模型切换严格以 X-03 基线回归为准，本批未凭感觉切换模型。

## 1. 阈值配置（V89）

迁移：`backend/src/main/resources/db/migration/V89__ai_scene_thresholds.sql`

| scene | 成功率下限 | 平均耗时上限 | 回落率上限 | 日均成本上限 |
| --- | --- | --- | --- | --- |
| QA_ASK | 0.9000 | 20000ms | 0.3000 | 10.0000 |
| QA_STREAM | 0.9000 | 30000ms | 0.3000 | 10.0000 |
| QA_GLOBAL | 0.9000 | 20000ms | 0.3000 | 10.0000 |
| QUESTION_GENERATE | 0.9000 | 30000ms | 0.3000 | 10.0000 |
| ESSAY_CORRECT | 0.9000 | 15000ms | 0.3000 | 10.0000 |
| LEARNING_ADVICE | 0.9000 | 30000ms | 0.3000 | 10.0000 |
| WEAK_POINTS | 0.9000 | 30000ms | 0.3000 | 10.0000 |

接口（仅管理员）：
- `GET /api/admin/statistics/ai-thresholds?days=30[&collegeId=N]`：按 `ai_call_logs` 真实聚合返回每个场景 `status`（`OK/BREACH/NO_DATA/DISABLED`）、读数和 `breaches[]`；传 `collegeId` 走院系口径（按 `courses.college_id` 内连接过滤，平台级 `course_id IS NULL` 调用不计入）。院系管理员不传也自动收敛到本院，显式传其他学院按 401 拒绝。
- `POST /api/admin/ai-scene-thresholds`：校级管理员按 `scene` upsert 阈值；至少配置一项，成功率/回落率限制在 0–1。
- 评估口径（2026-12-18 修正，见 §2.1）：**按 trace 归并**——成功率 = 该请求任一调用成功即成功；回落率 = 该请求任一调用发生回落即回落；耗时按 trace 求和（用户实际等待）；**纯客户端取消（`cancel`）从分母剔除**，另用 `cancelledCalls` 如实报出。日均成本 = 时间窗内按当前模型单价估算总成本 / 天数。只要场景内存在未配置单价的模型，`dailyCost=null` 且 `costNote` 明确“成本阈值未评估”，不以 0 冒充免费。

## 2. 真实读数与超阈值发现（2026-12-18 18:26，最近 30 天）

重启后端应用 V89（`logs/test-runs/20261218-start-backend-x06-v89.out.log`，Flyway 88→89 success）后，以 admin 调用 `GET /admin/statistics/ai-thresholds?days=30`：HTTP 200、7 个场景。

| scene | status | calls | successRate | avgMs | 说明 |
| --- | --- | --- | --- | --- | --- |
| QA_ASK | OK | 39 | 0.9231 | 18860 | 阈值内；成本因未配单价未评估 |
| QA_GLOBAL | OK | 4 | 1.0000 | 3583 | 阈值内 |
| ESSAY_CORRECT | OK | 2 | 1.0000 | 1663 | 阈值内 |
| LEARNING_ADVICE | **BREACH** | 50 | 0.4000 | 63760 | 成功率低于 0.9、平均耗时超过 30000ms |
| QA_STREAM | **BREACH** | 49 | 0.7347 | 56721 | 成功率低于 0.9、平均耗时超过 30000ms |
| WEAK_POINTS | **BREACH** | 31 | 0.3548 | 76600 | 成功率低于 0.9、平均耗时超过 30000ms |
| QUESTION_GENERATE | NO_DATA | 0 | — | — | 窗口内无调用 |

- 同次实测 `POST /admin/ai-scene-thresholds` upsert `QA_ASK` HTTP 200/code 200，场景名归一化为 `QA_ASK`。
- **超阈值可发现已被真实读数验证**；BREACH 是历史调用失败/延迟的真实暴露，不是阈值逻辑误报（指标原值见上表）。
- 成本阈值当前全部未评估：`ai_model_prices` 无单价配置（`dailyCost=null`）。单元测试覆盖了“有单价→估算日均成本→超上限 BREACH”和“未定价→不误判”。

### 2.1 超阈值根因定位与修复（2026-12-18 21:00–21:25）

不以“调阈值/调窗口”消红，而是用只读探针（`tools/ai/ai-call-log-probe.py`、`ai-call-log-recent.py`、`ai-call-log-failures.py`、`ai-thresholds-read.py`、`scene-breach-recheck.py`，同目录，从 `.env` 读口令且从不打印）打真实调用行定位。

**根因（四条，均有调用行证据）**

| 根因 | 证据 | 影响 |
| --- | --- | --- |
| ① 云端 DeepSeek 凭据被拒（HTTP 401） | 每次请求先落一行 `provider=deepseek, success=0, 401`，紧随 `provider=ollama, fallback_used=1` 成功 | 成功率永远打红、回落率顶在 100%，且每次白跑 0.8–1.7s |
| ② 一次请求落多行被当多次调用 | `trace_id=3b76c137…` 下同一场景两行 | 一次成功被稀释成“1 成功 1 失败” |
| ③ 客户端主动断开被记失败 | `id=576 QA_STREAM success=0 msg='流式调用未正常完成（cancel）'` | 用户点了停止，也算模型故障 |
| ④ 历史窗口（2026-11-20→12-02）ollama 未起/超时残留 | 失败行集中在该区间，`model=NULL`、错误为“无法连接 Ollama 服务” | 30 天窗口长期被历史失败压住 |

**修复（代码，非阈值）**
1. **主供应商熔断**：`RoutingLLMProvider` 在 `CREDENTIAL_REJECTED / NOT_CONFIGURED / QUOTA_OR_THROTTLED` 三类“不会自愈”失败后开窗（`ai.fallback.cooldown-seconds`，默认 120s，0 关闭）。窗口内直接回落本机 Ollama，不再白跑云端；`fallback_reason` 写 `COOLDOWN：…`，成功一次即清除窗口。
2. **阈值口径按 trace 归并**：`AiCallLogMapper.selectSceneMetrics` 改为子查询按 `COALESCE(trace_id, 'row-'||id)` 分组，`MAX(success)`/`MAX(fallback_used)`/`SUM(duration_ms)`；口径与“用户等待的一次请求”对齐。
3. **取消不算失败**：纯取消（`success=0` 且 `error_msg` 含 `cancel`）的 trace 从分母剔除，新增 `selectSceneCancelled` + `AiThresholdEvaluationVO.cancelledCalls` 如实报出。
4. **院系口径**：新增 `selectSceneMetricsForCollege / selectSceneCancelledForCollege / selectSceneModelUsageForCollege`，接口加 `collegeId`；院系管理员自动收敛本院，越权按 401 拒绝。

**修复后真实读数（2026-12-18 21:22，同样走真实 HTTP）**

| 窗口 | 场景 | calls | cancelledCalls | successRate | fallbackRate | avgMs | status |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 30 天 | LEARNING_ADVICE | 54 | 0 | 0.4259 | 0.0556 | 59198 | BREACH |
| 30 天 | QA_ASK | 61 | 0 | 0.8525 | 0.1475 | 13936 | BREACH |
| 30 天 | QA_STREAM | 43 | 0 | 0.8372 | 0.0000 | 10258 | BREACH |
| 30 天 | WEAK_POINTS | 35 | 0 | 0.4000 | 0.0857 | 68619 | BREACH |
| 7 天 | LEARNING_ADVICE | 4 | 0 | 0.7500 | 0.7500 | 2169 | BREACH |
| 7 天 | QA_ASK | 44 | 0 | 0.8636 | 0.2045 | 5403 | BREACH |
| 7 天 | QA_STREAM | 1 | 2 | 1.0000 | 0.0000 | 3673 | OK |
| 7 天 | WEAK_POINTS | 4 | 0 | 0.7500 | 0.7500 | 6760 | BREACH |
| 1 天 | QA_STREAM | 0 | 2 | — | — | — | NO_DATA（只有取消） |

- `QA_STREAM` 7 天从 0.7347 变 1.0000：2 次取消已从分母剔除并单列成 `cancelledCalls=2`，不再是“失败”。
- 30 天仍红的主因是历史残留（根因④）与云端 401 期间的回落标记，**按设计不隐藏**；1/7 天窗口是当前状态的口径。
- 熔断生效取证：`id=583/582` 同一 trace 只有 ollama 行、`fallback_reason=CREDENTIAL_REJECTED：COOLDOWN：熔断窗口内跳过主供应商，最近一次失败为 大模型 [deepseek] 凭据被拒（HTTP 401）…`，无额外 deepseek 白跑行（修复前每次都能看到成对的 deepseek 失败行）。
- 院系口径取证：`days=7 collegeId=1`（计算机学院，含 4178/4343）除 `QA_GLOBAL`（平台级、`course_id IS NULL`）外与全校一致；`collegeId=2`（电子信息学院）全部场景 `NO_DATA`——过滤真实生效，不是把全校数抄一遍。

**仍然红的两件事（外部依赖，不由代码决定）**
- 云端 DeepSeek Key 401：必须由项目主在控制台更换有效 Key，否则所有云端主链路继续回落本机，回落率不可能降到 0.3 以下。
- 7 天 `LEARNING_ADVICE/WEAK_POINTS` 各有 1 个 trace 是完全失败（云端 I/O error 且本机当时未接住），属真实失败，不洗白。
- 主供应商“超时/不可达/空响应 → 不回落”是既有设计（`LLMDegradationDrillTest` 演练 4/5 固化）：避免把另一模型的答案静默拼接给用户；因此云端抖动会如实呈现为 503 与失败率，而不是被回落掩盖。

## 3. 模型路由与 X-03 回归对照

- 现有模型路由仍为 `system_configs.ai.provider` 单主供应商 + 本机 Ollama 兜底；本轮**未切换默认模型**（无新的 X-03 回归证据前不靠感觉换模型）。
- 模型切换对照流程（必须遵守）：
  1. 固定同一份 X-03 评测集（120 题检索 + 20 题拒答 + 文档图策略）与同一参数；
  2. 切前记录基线：`docs/operations/active/x03-evaluation-baseline-20261218.md`（120 题 Hit@5 0.964 / Recall@5 0.710 / MRR@5 0.909；拒答准确率 0.900；文档图策略 0.900/0.589/0.760）；
  3. 切后重跑同集，要求指标不退化且成本有对照（按 `ai_model_prices` 单价 × 实际 token 估算），结果写入本文档“切换记录”小节后方可变更默认路由。
- 目前没有“切换前后对照表”的新增数据：本批不伪造对照结果，标注为待做项。

## 4. 边界与不可宣称

- 阈值为工程告警阈值，不等于“模型质量已达标”；BREACH 已按调用日志定位到四条根因并修掉其中三条工程缺陷（熔断、trace 归并、取消剔除），剩余“红”来自云端 401 与历史残留，见 §2.1，不是靠调阈值消红。
- 成本估算依赖管理员维护的 `ai_model_prices` 与当前单价；未定价模型不评估成本，成本不是财务结算数据。
- 本轮未修改默认模型路由，不得宣称“已完成基于 X-03 的模型切换”；仅在阈值/评估/流程层面落地。
- 院系级阈值视图已落地（接口 + 口径 + 越权收敛），但**没有对应的前端页面**：管理端目前没有 AI 阈值看板 UI，读数只能经接口/探针读取。这不等于“院系看板已可用”，要做 UI 需另立前端批次。
- 30 天窗口的 BREACH 含 2026-11-20→12-02 历史失败行，会随窗口自然衰减；不得用 1/7 天读数替代 30 天口径对外表述。