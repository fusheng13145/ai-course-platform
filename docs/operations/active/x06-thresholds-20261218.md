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
- `GET /api/admin/statistics/ai-thresholds?days=30`：按 `ai_call_logs` 真实聚合返回每个场景 `status`（`OK/BREACH/NO_DATA/DISABLED`）、读数和 `breaches[]`。
- `POST /api/admin/ai-scene-thresholds`：校级管理员按 `scene` upsert 阈值；至少配置一项，成功率/回落率限制在 0–1。
- 评估口径：成功率 = `success=1` 占比；回落率 = `fallback_used=1` 占比；耗时取 `AVG(duration_ms)`；日均成本 = 时间窗内按当前模型单价估算总成本 / 天数。只要场景内存在未配置单价的模型，`dailyCost=null` 且 `costNote` 明确“成本阈值未评估”，不以 0 冒充免费。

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

## 3. 模型路由与 X-03 回归对照

- 现有模型路由仍为 `system_configs.ai.provider` 单主供应商 + 本机 Ollama 兜底；本轮**未切换默认模型**（无新的 X-03 回归证据前不靠感觉换模型）。
- 模型切换对照流程（必须遵守）：
  1. 固定同一份 X-03 评测集（120 题检索 + 20 题拒答 + 文档图策略）与同一参数；
  2. 切前记录基线：`docs/operations/active/x03-evaluation-baseline-20261218.md`（120 题 Hit@5 0.964 / Recall@5 0.710 / MRR@5 0.909；拒答准确率 0.900；文档图策略 0.900/0.589/0.760）；
  3. 切后重跑同集，要求指标不退化且成本有对照（按 `ai_model_prices` 单价 × 实际 token 估算），结果写入本文档“切换记录”小节后方可变更默认路由。
- 目前没有“切换前后对照表”的新增数据：本批不伪造对照结果，标注为待做项。

## 4. 边界与不可宣称

- 阈值为工程告警阈值，不等于“模型质量已达标”；BREACH 场景尚未完成根因修复（历史失败/延迟需按调用日志继续排查）。
- 成本估算依赖管理员维护的 `ai_model_prices` 与当前单价；未定价模型不评估成本，成本不是财务结算数据。
- 本轮未修改默认模型路由，不得宣称“已完成基于 X-03 的模型切换”；仅在阈值/评估/流程层面落地。
- 院系级阈值视图未做：当前接口返回全校口径聚合（管理员），未按学院拆分。