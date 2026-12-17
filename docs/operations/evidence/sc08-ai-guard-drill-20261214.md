# SC-08 内容安全与熔断 · 真实演练记录（2026-12-14）

> 口径：本文件只记录**本机真实栈**上跑过的命令与读数；不把单测当演练证据，也不把演练当压测。
> 环境：Windows 原生服务（MySQL 3306 / Redis 6379 / Neo4j 7687 / MinIO 9000），后端 8080 `functional` 姿态，EngineHub 8600 在线。

## 1. 实现了什么

| 能力 | 位置 | 行为 |
| --- | --- | --- |
| AI 服务总开关 | `ai.service.enabled`（V79 插入 `system_configs`） | 显式 `false` → 所有 LLM 调用入口返回 **503**，运行时生效、无需重启 |
| 提问内容策略 | `ai.safety.enabled` + `ai.safety.blocked-terms` | 词表由管理员维护（中英文逗号/分号/换行分隔），命中 → **400**；不内置词表 |
| 统一判定入口 | `AiInvocationGuard`，由 `AIServiceImpl` 调用 | 问答/流式问答/追问续聊/作文批改等 LLM 入口统一过闸，避免新增入口绕过 |
| 异常调用量限流 | 既有 `AiQuotaInterceptor` + `AiQuotaService` | 按用户日请求数 / token 预算双重熔断，超限 **429** |
| LLM/检索降级 | 既有 `ContractPaths` + `HttpRagProvider` | 引擎不可达时按 503 契约降级为纯 LLM；不是本批新增 |

设计取舍：

- **词表在配置里，不在代码里。** 平台不应该把“什么能问”写死；管理员按学校口径维护，缺省为空即不拦截。
- **命中不回显命中词、不落提问原文。** 响应只给固定提示，日志只记“已拒绝调用”，避免词表被反推、敏感内容进日志。
- **归一化后再匹配。** NFKC + 小写，全角/半角、大小写不能绕过。
- **总开关放在门面而不是控制器。** 新增 AI 入口不会因为漏加一行而绕过止付。

## 2. 演练命令

```powershell
# 1) 起后端（functional：CSRF 关、登录限流 200）
$env:JAVA_HOME='C:\Program Files\Java\jdk-21'
$env:Path='C:\Program Files\Java\jdk-21\bin;'+$env:Path
python tools\ops\run-backend-for-e2e.py functional

# 2) 内容安全 + 总开关演练（真实登录 Cookie，不 mock）
python logs\test-runs\sc08_drill.py

# 3) 限流演练：把 student 当日请求计数置为 100，再请求一次
python logs\test-runs\sc08_quota_drill.py
```

## 3. 实测读数（2026-12-14 23:06–23:10）

```
[login] student/admin ok
[baseline] status=200 answer_len=356
[blocked] status=400 message=提问包含平台限制的内容，请调整表述后重试
[safety-off] status=200
[service-off] status=503 message=AI 服务已临时关闭，请稍后再试
[restored] status=200
[done] baseline=True

[quota] status=429 message=今日 AI 使用次数已达上限（100 次/日），请明日再试或联系管理员提额。
[quota] cleaned key=aicourse-platform:aiq:req:4:20261214
```

补充核对：

- Flyway `V79__ai_invocation_guard_configs.sql` 已应用（`Migrating ... to version "79"` / `Successfully applied 1 migration`）。
- 演练结束配置已复原：`ai.service.enabled=true`、`ai.safety.enabled=true`、`ai.safety.blocked-terms=''`。
- 后端日志只有一条 `AI 提问命中内容策略，已拒绝调用`，**未出现**提问原文或命中词（`Select-String` 检索 `枪手|代写|替考` 仅命中该 WARN 行本身不含词）。
- 限流键带 `StringRedisTemplate` 前缀 `aicourse-platform:`；清理后 `KEYS *aiq*` 只剩本轮基线产生的 `aiq:tok:4:*`，无 `aiq:req` 残留。

## 4. 可主张 / 不可主张

**可主张：**

- 管理员可在运行时关闭/恢复 AI 服务，所有 LLM 入口统一 503。
- 管理员维护的拦截词可在提问进入 LLM 前阻断，返回 400，且不泄露词表与提问原文。
- 单用户日请求数超限会返回 429，且计数原子自增（Redis Lua）。

**不可主张：**

- 这不是语义级内容审核：同义改写、隐喻、图片/文件内容都不会被词表拦住；没有接第三方内容安全 API。
- 这不是“全站限流”：429 只覆盖 AI 计费入口；登录限流、通用 IP 限流是另外的配置。
- 这不是压测结论：限流演练是“把计数置到上限再请求一次”，不证明高并发下的容量。