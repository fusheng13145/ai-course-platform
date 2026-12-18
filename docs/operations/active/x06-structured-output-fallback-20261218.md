# X-06 Phase C 第一版：结构化输出统一校验、降级归因与检索证据 trace（2026-12-18）

- 对应专项：X-06 LLM 工程可靠性与可观测（`docs/功能设计与迭代路线.md` §8）
- 本轮范围：X-06-2 结构化输出统一校验/重试；X-06-3 调用级降级归因（provider/model/fallback）与检索证据 trace（retrieval_mode/source_count/source_ids_json）。不等同于 X-06 全部完成。
- 结论先行：**已实现并由定向单测 + 真实重启迁移 + 真实 QA 调用验证**；prompt 版本登记/回放、成本/延迟/成功率阈值、降级演练仍待后续批次。

## 1. 实现内容

| 任务 | 实现 | 落点 |
| --- | --- | --- |
| X-06-2 结构化输出校验 | 新增 `StructuredOutputValidator`：剥离 ```json 代码围栏、解析 JSON；当 schema 为标准 JSON Schema（含 `type`/`required`/`properties`/`items`/`$schema`）时递归校验 `type`/`required`/`properties`/`enum`/`items`；非标准示例 schema 仅做合法 JSON 校验 | `backend/src/main/java/com/aicourse/ai/domain/llm/StructuredOutputValidator.java` |
| X-06-2 有界重试 | `AiCoreComponent.callLlm` 在 `jsonSchema != null` 时校验返回值；非法时把错误原因回填为一条 system 指令后重试，重试次数由 `ai.structured-output.max-retries` 控制（默认 1，钳制 0–2）；耗尽后计入失败指标并记录失败日志，抛 `LLMUnavailableException(EMPTY_RESPONSE)`（HTTP 503）；成功时返回归一化 JSON（去围栏），不落脏数据 | `backend/src/main/java/com/aicourse/ai/domain/AiCoreComponent.java` |
| X-06-3 降级归因 | 新增 `LLMRoutingTrace`（primary/actual provider、actual model、fallbackUsed、fallbackReason）；`LLMProvider` 增加默认 `consumeRoutingTrace()`；`RoutingLLMProvider` 在同步、结构化、流式调用中记录实际走本机 Ollama 的回落及失败类别原因，消费后清理 ThreadLocal | `ai/infrastructure/llm/LLMRoutingTrace.java`、`LLMProvider.java`、`ai/domain/llm/RoutingLLMProvider.java` |
| X-06-3 调用日志落库 | `ai_call_logs` 新增 `fallback_used TINYINT(1) NOT NULL DEFAULT 0`、`fallback_reason VARCHAR(255) NULL`（V86）；`AiCoreComponent` 的同步/流式 `logCall` 消费归因并以实际 provider/model 落库；`AiCallLog`/`AiCallLogService`/`AiCallLogServiceImpl` 支持归因字段 | `backend/src/main/resources/db/migration/V86__ai_call_log_fallback_attribution.sql`、`ai/model/AiCallLog.java`、`ai/domain/AiCallLogService*.java` |
| X-06-3 检索证据 trace | `ai_call_logs` 新增 `retrieval_mode VARCHAR(32)`、`source_count INT`、`source_ids_json VARCHAR(1024)`（V87）；`AiCallContext` 支持 `attachEvidence(mode, sourceIds)` 并随 `Snapshot` 带入流式落库；`AiRagComponent.ragAsk` 记录 `ENGINE/LOCAL` 与来源 ID，`AiDialogueComponent.streamChat/generateQuestion` 记录检索模式/来源数/来源 ID（最多 20 个，截断 1024） | `V87__ai_call_log_retrieval_evidence.sql`、`ai/model/AiCallContext.java`、`ai/domain/AiRagComponent.java`、`AiDialogueComponent.java`、`AiCallLog*.java` |
| 迁移白名单 | 同步 `DemoSeedMigrationIsolationTest` 与 `application-contract-test.yml` 追加 V86 | `backend/src/test/...` |

## 2. 验证证据

### 2.1 定向单测

命令（工作目录 `backend/`）：

```powershell
mvn "-q" "-Dtest=StructuredOutputValidatorTest,RoutingLLMProviderTest,AiCoreComponentTest,AiCallLogServiceImplTest,DemoSeedMigrationIsolationTest" "-Djacoco.skip=true" test
```

- 结果：exit code 0；测试数 54，Failures 0，Errors 0，Skipped 0。
- 新增/覆盖用例：
  - `StructuredOutputValidatorTest`：代码围栏剥离、非 JSON 拒绝、标准 JSON Schema 缺必填/类型不符/enum 拒绝、示例 schema 不误判。
  - `AiCoreComponentTest`：结构化非法→重试成功并归一化；始终非法→有界重试后 `EMPTY_RESPONSE/503` 且失败指标只记一次；schema 不一致触发重试；流式日志带 `fallbackUsed=false`。
  - `RoutingLLMProviderTest`：同步主成功记录主归因；云端 402 回落记录 `actualProvider=ollama/fallbackUsed=true` 且 consume 后清理；流式失败回落记录归因。
  - `AiCallLogServiceImplTest`：`fallback_used/fallback_reason` 落库与截断；旧重载默认 `0/null`。
  - `DemoSeedMigrationIsolationTest`：V86 加入结构迁移白名单。

### 2.2 真实重启与迁移

- 本机重启后端后 Flyway 日志：`Current version of schema ai_course_platform: 85` → `Migrating schema ... to version "86 - ai call log fallback attribution"` → `Successfully applied 1 migration ... now at version v86`。
- MySQL 实测：`flyway_schema_history` 中 version 85/86/87 均 `success=1`；`ai_call_logs` 新增列存在：`fallback_used`、`fallback_reason`（V86）与 `retrieval_mode`、`source_count`、`source_ids_json`（V87）。
- 启动日志保存于 `logs/test-runs/20261218-start-backend-x06.out.log`、`20261218-start-backend-x06-v87.out.log`（忽略目录）。

### 2.3 真实 QA 调用验证（V87 检索证据）

- 重启后以演示学生账号（复用 `tools/e2e/e2e_deep_verify.py` 登录口径，口令不入文档）调用 `POST /api/ai/qa/ask`（`courseId=4178`，问题「TCP 和 UDP 的区别是什么？」）：HTTP 200，`code=200`，`mode=ENGINE`，`sources=5`。
- 随后查询 `ai_call_logs` 最新 `QA_ASK` 行：`provider=ollama`、`model=qwen2.5:7b-instruct`、`success=1`、`fallback_used=0`、`retrieval_mode=ENGINE`、`source_count=5`、`source_ids_json=["76","50","80","90","104"]`。
- 结论：单次问答的「检索模式/来源数/来源 ID/实际模型/降级归因」已可在一条调用日志中按 trace 还原。

## 3. 行为变化

- 业务调用只要传了 `jsonSchema`，模型返回非法 JSON/不满足标准 schema 时会在统一出口重试（默认 1 次），仍失败则返回 503 错误而不是把坏 JSON 交给业务解析。
- 发生云端→本机 Ollama 回落时，`ai_call_logs` 的 `provider/model` 记录实际执行者，并新增 `fallback_used=1` 与 `fallback_reason`（失败类别 + 上游摘要，截断 255）；不再错误记成云端模型。
- 流式调用结束时同样消费路由归因并异步落库。

## 4. 边界与不可宣称

- **未完成 prompt 版本登记/回放**：本轮未新增 `prompt_version`；`ai_call_logs` 仍无法回答“这次变化由哪版提示词引起”。
- **trace 证据链已覆盖检索模式/来源数/来源 ID**：可按 trace 还原“检索→生成→降级”调用链路；但尚未覆盖多轮历史来源合并等所有业务分支，且只在 `ragAsk/streamChat/generateQuestion` 挂接。
- **未完成成本/延迟/成功率阈值与降级演练**：X-06-4/X-06-5 仍待做；不得宣称“LLM 可靠性已达标/降级演练已通过”。
- 校验仅覆盖传入的 schema；当前业务侧大量 schema 是示例 JSON 而非标准 JSON Schema，内层业务字段是否齐全仍由各调用方负责。
- `ai_call_logs` 新增字段仅对 V86 应用后的新调用有意义，历史数据不可回填。