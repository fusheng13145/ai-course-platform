# X-06-1 Prompt 版本登记与调用回放（2026-12-18）

- 对应专项：X-06 LLM 工程可靠性与可观测（`docs/功能设计与迭代路线.md` §8）
- 本轮范围：建立 prompt 版本登记表 + 调用日志 `prompt_key/prompt_version` 字段 + 真实 QA 调用验证。
- 结论先行：**第一版已落地**；同一场景可查当前版本，每次调用日志记录命中的 key/version；提示词全文快照归档与 X-03 回归结果仍待补充（本批未修改任何提示词内容，因此无回归退化风险，但变更流程已固化）。

## 1. 版本登记表

文件：`backend/src/main/resources/prompts/prompt-registry.json`

| prompt_key | 当前版本 | 业务场景 | 代码落点 |
| --- | --- | --- | --- |
| `rag` | 1.0.0 | 课程知识库 RAG 问答（引擎证据 + 图谱知识点接地） | `AiRagComponent.ragAsk` |
| `qa_stream` | 1.0.0 | 流式问答（课程资料接地 + 可选助手人设） | `AiDialogueComponent.streamChat` |
| `question` | 1.0.0 | AI 出题（固定 JSON 键、不得超纲） | `AiDialogueComponent.generateQuestion` / `AiStructuredComponent` |
| `chat` | 1.0.0 | 单轮/多轮对话与继续对话 | `AiDialogueComponent.chat` |
| `content` | 1.0.0 | 写作纠错/润色/评语润色与内容摘要 | `AiDialogueComponent.generateContent/generateSummary` |
| `plagiarism` | 1.0.0 | 文本相似度/查重分析 | `AiDialogueComponent.checkPlagiarism` |
| `recommend` | 1.0.0 | 学习推荐/路径推荐（结构化 JSON） | `AiStructuredComponent` |
| `extract_graph` | 1.0.0 | 知识点/图谱候选抽取（结构化 JSON） | `AiStructuredComponent` |
| `analyze` | 1.0.0 | 学情/作答/异常分析（结构化 JSON） | `AiStructuredComponent` |

## 2. 语义版本与变更约定

- **主版本（MAJOR）**：输出契约或防幻觉约束发生不兼容变更（例如 JSON 键变更、拒答口径改变）。
- **次版本（MINOR）**：新增规则、证据段或上下文段。
- **修订（PATCH）**：措辞修正、示例调整，不改变语义约束。
- 任何版本变更必须：① 修改 `prompt-registry.json` 的 `version` 与 `changeLog`；② 补齐 `x03Regression`（对应评测基线回归结果）；③ 不得直接改旧迁移，数据库字段只增不改。
- 运行时 `PromptRegistry.current(key)` 返回当前版本；未登记 key 返回 `unregistered` 且不阻断调用，但新增场景必须补登记。

## 3. 调用日志落库

- 迁移 `V88__ai_call_log_prompt_version.sql`：`ai_call_logs` 新增 `prompt_key VARCHAR(64)`、`prompt_version VARCHAR(32)`。
- 同步/结构化调用：`AiCoreComponent.logCall(type, ...)` 优先用 `AiCallContext.promptKey/Version`，否则以调用方 `type` 反查 `PromptRegistry`。
- 流式调用：`AiDialogueComponent.streamChat` 在 `AiCallContext.capture()` 前 `attachPrompt("qa_stream", currentVersion)`，由 `Snapshot` 带到终止回调落库。

## 4. 验证证据

- 定向单测：`PromptRegistryTest`（9 个核心 key 已登记、未知 key 返回 unregistered）、`AiCoreComponentTest`（日志带 prompt key/version）、`AiCallLogServiceImplTest`（落库字段）、`AiCallContextTest`（快照携带 prompt 字段）。
- 真实重启迁移：Flyway `Current version: 87` → `Migrating ... to version "88 - ai call log prompt version"` → `Successfully applied 1 migration ... now at version v88`；日志 `logs/test-runs/20261218-start-backend-x06-v88.out.log`。
- 真实 QA 调用（演示学生账号，复用 `tools/e2e/e2e_deep_verify.py` 登录口径）：`POST /api/ai/qa/ask` courseId=4178 HTTP 200，`mode=ENGINE`；最新 `ai_call_logs` 行：`scene=QA_ASK`、`provider=ollama`、`model=qwen2.5:7b-instruct`、`success=1`、`retrieval_mode=ENGINE`、`source_count=5`、`prompt_key=rag`、`prompt_version=1.0.0`。

## 5. 边界与不可宣称

- **提示词全文快照未入版本库**：当前登记表保存版本号、来源、描述与变更记录，日志保存 key/version；未把每个历史版本的完整提示词文本/template 归档到独立版本库，因此“回放”目前指按 key/version 定位到登记版本与源码位置，不等于一键重放任意历史 prompt 全文。后续可将提示词抽为资源模板并保存哈希/全文快照。
- **X-03 回归结果待补**：本轮是初始登记、未改提示词内容，`changeLog` 的 `x03Regression` 明确标注待补；不得宣称“已完成提示词-driven 评测回归”。
- 未登记的新 `type` 会以 `unregistered` 落库，不阻断业务；这不等于该场景已有受控 prompt 版本。
- 历史 `ai_call_logs` 行（V88 之前）`prompt_key/prompt_version` 为空，不可回填。