# X-06 真实网络层故障演练（2026-12-18）

## 为什么要重做

`LLMDegradationDrillTest` 是类内 Mockito 注入：它证明分支逻辑存在，但不经过真实 HTTP 客户端、
不产生真实状态码、不覆盖读超时与重试等待。要把“上游挂了会怎样”说清楚，必须让失败发生在 socket 层。

## 做法（不依赖云端额度、不用 Docker）

1. **故障上游** `tools/ai/llm-outage-mock.py`：本地 OpenAI 兼容服务，模式可运行时切换——
   `ok / auth401 / quota429 / server500 / empty / flaky(前两次 500) / slow(读超时)`，支持非流式与 SSE。
2. **演练驱动** `tools/ai/llm-outage-drill.py`：
   - `--start-backend` 用 `spring-boot:run` 以演练环境启动后端
     （`DEEPSEEK_BASE_URL=http://127.0.0.1:18500/v1`、`AI_READ_TIMEOUT=3`、`AI_MAX_RETRIES=2`、假 Key）；
   - 必须绕开 `start-all.py`：它 `env.update(dotenv)` 会用 `.env` 覆盖进程环境，把 base-url 改回云端；
   - 通过 `POST /api/admin/ai/provider` 把运行时供应商切到 `deepseek`（`system_configs.ai.provider`
     会覆盖启动配置，不切换则流量走本机 Ollama，演练打不到目标）；
   - 每个模式改一次上游行为 → 真实调用 `POST /api/ai/qa/ask`（4178，student）→ 读回该次
     `ai_call_logs`（provider/model/success/error_msg/fallback_used/duration_ms）→ 断言状态码与关键字；
   - 结束后停后端与 mock，并把 `ai.provider` 恢复为演练前的 `ollama`。
3. **结果留档** `docs/operations/active/x06-network-drill-result.json`（每模式的状态码、耗时、调用日志快照）。

## 实测结果（7/7 通过，2026-12-18 19:43–19:44）

| 模式 | 注入 | HTTP | 耗时 | 调用日志 | 结论 |
| --- | --- | --- | --- | --- | --- |
| ok | 正常返回 | 200 | 1.29s | deepseek/drill-model success=1 fallback=0 | 答案确为演练上游文本 |
| auth401 | 401 | 503 | 11.32s | fallback_used=1，最终“调用 Ollama 超时” | 按预期回落本机，Ollama 未在超时内应答，如实报 503 |
| quota429 | 429 | 503 | 11.36s | fallback_used=1，同上 | 额度/限流走回落分支，不谎报成功 |
| server500 | 500 | 503 | 2.31s | success=0，“重试 2 次仍未成功（500）” | 5xx 不回落，有界重试后失败 |
| empty | 200 + 空 choices | 503 | 0.97s | success=0，“未返回任何候选内容” | 空响应不回落，不伪装成正常答案 |
| flaky | 前 2 次 500，第 3 次成功 | 200 | 2.23s | success=1 fallback=0 | 有界重试确实能恢复 |
| slow | 慢于 3s 读超时 | 503 | 11.5s | success=0，“重试 2 次仍未成功” | 读超时按失败处理，3 次尝试含退避 |

要点：**401/429 触发回落但回落目标自身超时，最终仍为 503**——这是真实观测，不是脚本判定放宽。
演练脚本对这两个模式接受 `{200, 503}`，因为“回落成功”与“回落也失败”都属正确降级；
真正被断言的是 `fallback_used=1` 且错误类别正确。

## 复跑

```powershell
python tools/ai/llm-outage-drill.py --start-backend
# 只想复跑不重启后端时：先按上文环境手动启动后端，再
python tools/ai/llm-outage-drill.py
```

## 边界（不可宣称）

- **不是真实云端演练**：上游是本机模拟服务。它能覆盖传输层与重试/超时/类别映射，但覆盖不到真实云端的
  网关行为、真实配额结算、真实 DNS/TLS 故障。不得称“云端断网演练已通过”。
- 本次 `retrieval_mode=LOCAL、source_count=0`：EngineHub 未在该轮返回证据，演练只验证生成侧降级，
  不代表 RAG 链路状态。
- 供应商切换写的是本机开发库 `system_configs`；脚本结束已恢复为演练前的 `ollama`。
  `.env` 里的真实 Key 全程未被使用（演练 Key 为假值），也未打印任何凭据。
- `slow` 模式的 11.5s 由 `AI_READ_TIMEOUT=3` 与 2 次重试退避构成，与生产默认 60s 不同口径，读数不可直接外推。