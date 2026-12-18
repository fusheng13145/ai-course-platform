# X-06 LLM 工程可靠性与可观测现状审计（Phase A）

- 日期：2026-12-18
- 范围：`backend/src/main/java/com/aicourse/ai/`（LLM 路由、调用入口、调用日志/成本）、`backend/src/main/resources/db/migration/`（`ai_call_logs`）、`docs/功能设计与迭代路线.md` §8 X-06。
- 结论先行：已有“路由热切换 + 云端额度/凭据失败回落 Ollama + 调用日志/token 估算 + 成本看板 + 输入输出护栏”的基础，但缺 **prompt 版本、统一结构化输出校验、降级归因可观测、成本/延迟门禁与演练**；本文件只做现状审计与 Phase A/C 任务拆解，不等于能力已完成。

## 1. 已有能力（代码核对）

| 能力 | 代码位置 | 当前事实 | 边界/注意 |
| --- | --- | --- | --- |
| 供应商路由 | `ai/domain/llm/RoutingLLMProvider.java` | 按 `system_configs.ai.provider` 运行时热切换 deepseek/openai/qwen/ollama | 无统一“任务类型→模型”路由；只按当前 provider 单选 |
| 云端失败回落 | `RoutingLLMProvider.shouldFallbackToOllama` | DeepSeek 出现 `NOT_CONFIGURED` / `CREDENTIAL_REJECTED` / `QUOTA_OR_THROTTLED` 时，若本机 Ollama 已配置则自动回落 | 网络不可达/超时/空响应不回落，原样抛 503（设计取舍，需在演练中验证用户提示） |
| 流式回落 | `RoutingLLMProvider.stream` | 主供应商未配置且 Ollama 可用时直接走 Ollama；流错误在额度/凭据类时 `onErrorResume` 回落 | 需验证部分 token 已输出后的回落行为与日志 |
| 调用入口 | `ai/domain/AiCoreComponent.java` | `completeAndSanitize` / `callLlm` 统一估算输入 token、计时、失败计数、落调用日志；输出经 `PromptGuard.sanitizeOutput` | `callLlm` 对 `jsonSchema` 只传提示，不统一校验返回值是否为合法 JSON/符合 schema |
| 结构化输出提示 | `OpenAiCompatibleProvider.completeJson` / `OllamaProvider.completeJson` | 将 `jsonSchema` 拼入 system 提示；OpenAI 兼容端带 `response_format=json_object` | 属“提示约束”，不是本地强校验；各业务调用方自行解析，失败形态未统一 |
| 调用日志 | `ai/model/AiCallLog.java`、`AiCallLogServiceImpl.java`、迁移 `V8__ai_call_logging.sql`、`V73__ai_trace_id.sql` | 记录 `user_id/course_id/scene/trace_id/provider/model/prompt_tokens/completion_tokens/duration_ms/success/error_msg`；落库失败不影响主流程 | 无 `prompt_version`、无检索证据/来源、无“实际降级目标/降级原因”字段 |
| token/成本/配额 | `AiQuotaService`、`AiCostApplicationService`、`V78__ai_model_prices.sql` | token 用统一估算口径；成本按模型单价现算，未配价返回 null 并列入 `unpricedModels`；容量/用量统计已有接口 | 有看板，未见成本/延迟/成功率阈值告警与发布门禁 |
| 护栏 | `PromptGuard`（`AiCoreComponent.buildMessages` / `sanitizeOutput`） | 输入侧中和角色注入，输出侧做内容清洗 | 不针对“超纲题先拒答再给答案”的 leakage 做运行时拦截；X-03 已能测出该失败形态 |

## 2. 关键缺口（按影响排序）

1. **prompt 无版本登记与回放**：提示词分散在 Java 字符串、`ai_assistants.system_prompt` 与业务拼装中；`ai_call_logs` 没有 prompt 版本，prompt 变更后无法回答“这次质量变化由哪版提示词引起”。
2. **结构化输出没有统一校验/重试**：`jsonSchema` 只是提示文本；`AiCoreComponent.callLlm` 直接返回清洗后的字符串，业务侧各自 parse。非法 JSON/缺字段/类型错误无法在统一层拦截，也不会自动降级到可用响应。
3. **降级不可归因**：真实走 Ollama 兜底时，`providerName()` / `providerModel()` 仍读取路由配置的“主供应商/主模型”，调用日志可能记成云端模型；无法从 `ai_call_logs` 准确统计降级次数与降级路径。
4. **trace 缺证据链**：虽有 `trace_id`，但日志未记录本次检索来源/证据 ID、RAG 模式（ENGINE/EXTRACTIVE/LOCAL）、降级原因；排查“答错是检索没给资料还是模型幻觉”要翻多个表。
5. **无成本/延迟门禁**：成本与容量看板已有，但缺预算阈值、超阈值告警、评测驱动的模型路由策略；无法防止某场景把模型成本打穿。
6. **降级演练未固化**：已有设计说明与部分单测，但缺统一可复跑演练脚本/记录（401/402/429/超时/空响应/主供应商未配置/流式中断），无法作为 Phase C 验收证据。

## 3. Phase A 先做的审计产物与 Phase C 实施清单

| 编号 | 任务 | 交付/落点 | 验收 |
| --- | --- | --- | --- |
| X-06-1 | prompt 版本登记设计：为每个业务场景定义 `prompt_key` + 语义版本 + 变更记录，调用上下文透传并写入调用日志（迁移与字段待评审后再改） | **已完成第一版（2026-12-18）**：`prompts/prompt-registry.json` 登记 9 个核心 key/版本/变更记录；`PromptRegistry` 查询；V88 新增 `ai_call_logs.prompt_key/prompt_version`；`AiCoreComponent` 同步/结构化与 `streamChat` 流式落库；真实 QA 调用验证 `prompt_key=rag/prompt_version=1.0.0`；见 `x06-prompt-registry-20261218.md` | 同一场景可查当前版本（已满足）；每次调用可按 key/version 定位登记版本（已满足）；提示词全文快照归档与变更附 X-03 回归结果仍待后续补齐（本轮未改提示词内容） |
| X-06-2 | 结构化输出统一校验：在统一出口解析 JSON 并按调用方 schema 校验；失败有界重试/降级/明确错误，不落脏数据 | **已完成第一版（2026-12-18）**：`StructuredOutputValidator` + `AiCoreComponent.callLlm`（默认重试 1 次、最终 `EMPTY_RESPONSE/503`）；见 `x06-structured-output-fallback-20261218.md` | 非法 JSON/缺字段用例被拦截；有重试上限与失败日志；原有调用方回归通过（待全量回归） |
| X-06-3 | 降级归因可观测：记录实际 provider/model、是否回落、回落原因；`trace_id` 关联检索模式/来源数与证据 ID | **已完成第一版（2026-12-18）**：`LLMRoutingTrace` + `RoutingLLMProvider` 同步/结构化/流式归因；V86 `fallback_used/fallback_reason`、V87 `retrieval_mode/source_count/source_ids_json` 已应用；`ragAsk/streamChat/generateQuestion` 挂接检索证据；真实 QA 调用验证 `mode=ENGINE/sources=5/实际模型=ollama qwen2.5:7b-instruct` 落库；见 `x06-structured-output-fallback-20261218.md` | 真实触发 Ollama 回落时日志记实际目标与原因（单测已覆盖；当前本机默认 provider=ollama）；按 trace 可还原“检索→生成→降级”链路（已真实 QA 验证）；云端 402 回落真实演练留待 X-06-4 |
| X-06-4 | 降级与故障演练：覆盖 401/402/429/超时/空响应/主供应商未配置/流式中断，记录用户可见提示与恢复时间 | **已完成第一版（2026-12-18）**：`LLMDegradationDrillTest` 8 例覆盖 401/402/429/超时/空响应/未配置/流式部分输出/恢复；流式部分输出后改为不回落拼接；记录见 `x06-degradation-drill-20261218.md` | 上游故障不裸抛 5xx/空白；回落记录完整；演练可复跑（Mockito 故障注入；真实云端断网/限流演练待有云端额度时另做） |
| X-06-5 | 成本/延迟/成功率阈值与路由：给关键场景设预算与阈值，基于 X-03 评测选择模型，不靠感觉换模型 | **已完成第一版（2026-12-18）**：V89 `ai_scene_thresholds` 配置 7 个关键场景；`GET /admin/statistics/ai-thresholds` 真实读数评估；`POST /admin/ai-scene-thresholds` 校级管理员维护；真实 30 天读数发现 LEARNING_ADVICE/QA_STREAM/WEAK_POINTS BREACH，QA_ASK/QA_GLOBAL/ESSAY_CORRECT OK，成本因未定价不评估；见 `x06-thresholds-20261218.md` | 超阈值可发现（真实读数已验证）；模型切换前后 X-03 回归不退化且成本有对照（流程已固化，本批未切模型、无新对照数据） |

## 4. 边界与不可宣称

- 当前完成 Phase A 审计 + Phase C 第一版（X-06-1 prompt 版本登记、X-06-2 结构化输出校验/重试、X-06-3 调用级降级归因/检索证据 trace、X-06-4 确定性降级演练、X-06-5 场景阈值与超阈值发现，V86–V89）；X-06 仍为**部分完成**，不得宣称“LLM 可靠性已达标/降级演练已通过”。
- 剩余：X-06-1 提示词全文快照归档与 X-03 回归附注、X-06-4 真实云端断网/限流演练、X-06-5 基于 X-03 的模型切换对照与院系视图；以及 X-06 超阈值场景（LEARNING_ADVICE/QA_STREAM/WEAK_POINTS）的根因修复。
- `ai_call_logs` 自 2026-10-13 起才有数据，历史调用不可回填；新增字段的统计需注明起算时间。
- 成本为按当前单价估算值，不是财务结算数据；未配价模型继续返回 null，不用 0 冒充免费。
- 本次未改 Java 代码，审计依据为源码静态核对；后续改调用链须按后端全量门禁验证。