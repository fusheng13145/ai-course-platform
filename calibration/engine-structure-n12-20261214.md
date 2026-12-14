# 引擎结构 N12 + 真实启动冒烟（2026-12-14）

> 对应提交：`aca45b1d refactor(engine): 按职责重命名残余泛化模块`
> 目的：证明 N7–N12 的结构拆分与改名没有改变 HTTP 契约、启动拓扑与 4178 检索行为。

## 1. 静态与单元门禁

| 项 | 命令 | 读数 |
| --- | --- | --- |
| Python 引擎 | `python -m pytest ai-engine/tests -q` | **266 passed / 1 skipped**（收集 267） |
| 脚本/守卫 | `python -m pytest scripts/tests -q` | **263 passed / 3 skipped / 15 subtests** |
| 后端 | `cd backend && mvn -B -o -q test -DskipITs` | **5272 tests / 0 failures / 0 errors / 1 skipped**（404 个 surefire 报告文件） |
| 前端 | `cd frontend && npm run build` | 构建通过（Vite，2.75s） |
| 契约对齐 | `python scripts/check-contract-alignment.py` | Java 28 / Python 45；**缺口 0、快照漂移 0、28/28 对齐** |

`ai-engine/tests` 分套件收集数：`knowledge_graph` 64、`retrieval/docgraph` 116、
`fine_tuning` 55（54 passed + 1 skip）、`api` 10。

## 2. 真实 8600 启动冒烟

启动方式（先加载项目 `.env`，不打印任何值）：

```powershell
$env:PYTHONPATH='ai-engine\src'
python -m aicourse_ai.app
```

| 探针 | 结果 |
| --- | --- |
| `GET /health` | `200`，`mode=ENGINE_HUB`，`kg/retrieval/ft` 三项 `ready=true` |
| `GET /api/v1/graph/health` | `status=ok`，`backend=neo4j` |
| `GET /api/v1/rag/health` | `status=ok`，引擎 `available=true`、`functional=true`、`dep_errors=[]` |
| `GET /api/v1/deepgraph/health` | `status=ok`，`neo4j.reachable=true` |
| `GET /api/v1/fine-tune/health` | `status=ok`，`engine_available=true`、`deps_missing=[]` |

> 未加载 `.env` 时 KG 会按设计回落到 `memory` 后端；生产/联调口径必须带项目 `.env`，
> 本次冒烟是加载 `.env` 后测得 `backend=neo4j`。

## 3. 4178 业务链路

| 探针 | 结果 |
| --- | --- |
| `GET /api/v1/graph/course/4178` | **564 节点 / 2095 边**（与 `docs/当前状态与待办.md` K-02 口径一致） |
| `POST /api/v1/graph/path/plan`（7000001 → 7000006，max_hops=5） | **1 hop**，`PREREQUISITE`，不经过章节/归属边 |
| `POST /api/v1/rag/retrieve`（`TCP 三次握手`，course_id=4178，top_k=5） | **5 条结果**；top1 `document_id=45`、`relevance_score=1.0`、`retrieval=QUERY`、`rerank_score=0.9994` |

## 4. 结论

- N7–N12 的结构动作没有造成能力缺失：三能力健康探针全部就绪，KG 走 Neo4j、检索走 4178 真实语料、微调引擎可用。
- HTTP 契约无漂移：Java 声明端点全部由 Python 覆盖，契约快照差异为 0。
- 改名只影响内部模块路径与测试补丁面；对外路径、响应字段与降级信封保持不变。

## 5. 复跑提示

- 冒烟前确认 8600 未被旧进程占用；停止后 `netstat` 可能仍有 `TIME_WAIT`，不影响下次启动。
- 日志落在 `logs/engine-smoke-<date>/`（忽略目录，不入库）。
