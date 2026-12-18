# X-06-4 LLM 降级与故障演练记录（2026-12-18）

- 对应专项：X-06 LLM 工程可靠性与可观测
- 演练对象：`RoutingLLMProvider`（主供应商→本机 Ollama 路由、回落、归因）与 `LLMUnavailableException` 协议级错误语义
- 可复跑命令（工作目录 `backend/`）：

```powershell
mvn "-q" "-Dtest=LLMDegradationDrillTest,RoutingLLMProviderTest" "-Djacoco.skip=true" test
```

- 结果：`LLMDegradationDrillTest` 8 例全过（Tests run: 8, Failures: 0, Errors: 0, Skipped: 0）；`RoutingLLMProviderTest` 全过。
- 测试类：`backend/src/test/java/com/aicourse/ai/domain/llm/LLMDegradationDrillTest.java`

## 1. 演练矩阵

| # | 上游故障场景 | 行为预期 | 实测结果 |
| --- | --- | --- | --- |
| 1 | 主供应商 401（`CREDENTIAL_REJECTED`） | 回落本机 Ollama；返回可用回答；trace `actualProvider=ollama/fallbackUsed=true/fallbackReason` 含类别 | PASS |
| 2 | 主供应商 402（`QUOTA_OR_THROTTLED`） | 同上，用户拿到本机回答而非报错 | PASS |
| 3 | 主供应商 429（`QUOTA_OR_THROTTLED`） | 同上，回落并记录归因 | PASS |
| 4 | 主供应商超时/不可达（`UPSTREAM_UNREACHABLE`） | 按既有设计不回落；抛 `LLMUnavailableException`，HTTP 503 语义、消息非空；不误记回落 | PASS |
| 5 | 主供应商空响应（`EMPTY_RESPONSE`） | 不回落；抛 `EMPTY_RESPONSE/503`，不返回空白答案 | PASS |
| 6 | 主供应商未配置（`NOT_CONFIGURED`）+ Ollama 可用 | 流式直接走 Ollama，不产生“正常结束但零 token”的空流；trace 归因 `NOT_CONFIGURED` | PASS |
| 7 | 流式已输出部分 token 后上游报错 | **不回落拼接第二段答案**；错误向上传播，由 SSE 错误帧收口；trace 不记回落 | PASS（本轮修复：原实现会拼接“前半段+本机完整回答”，现已阻止） |
| 8 | 故障恢复 | 主供应商重新成功时，返回云端回答且 trace 归因回到主供应商（`fallbackUsed=false`） | PASS |

## 2. 用户可见提示与协议语义

- 同步失败统一为 `LLMUnavailableException`（`BusinessException` 子类，HTTP 503）：409/401/402/429 若可回落则由 Ollama 正常回答；不可回落场景（超时/空响应/流式中断）返回 503 错误文本，不返回占位套话或空白。
- 流式场景：未输出 token 前可回落；已输出后报错不再拼接，前端通过错误帧区分“正常结束”和“连接中断”。
- 调用日志（V86/V87/V88）：`fallback_used/fallback_reason`、`retrieval_mode/source_count/source_ids_json`、`prompt_key/prompt_version` 可还原本次调用是否降级、降级原因与命中证据。

## 3. 边界与不可宣称

- 本次演练通过 Mockito 模拟供应商异常来驱动真实的 `RoutingLLMProvider` 逻辑，属于**可复跑的确定性故障注入**；不是对真实 DeepSeek 服务做断网/限流演练（当前本机默认 `provider=ollama`，真实云端 402 回落等外部演练需有可用云端额度时另行执行）。
- 演练不覆盖网络层重试、熔断恢复时间指标与多实例集群行为；不得宣称“LLM 可靠性已达标/生产级高可用已验证”。
- 恢复时间仅在单测级别验证“故障后下一次调用成功”；生产级恢复时间需结合监控与目标环境压测另证。