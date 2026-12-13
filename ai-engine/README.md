# AI Engine

`ai-engine` 是 AI 助教平台的唯一 Python 引擎。它替代原来的 `python-services` 多目录布局，
用**一个进程、一个端口、四个能力切片**承载全部 AI 能力，HTTP 契约保持不变。

## 1. 设计目标

1. **按能力切开，不按技术层堆文件。** 每个业务能力拥有自己的路由、服务、仓储与管线，
   接手人打开一个目录就能看到该能力的完整边界。
2. **依赖方向单向。** `api -> capability -> core`，能力之间不互相 import；
   跨能力协作通过显式桥接模块（如 `document_graph/kg_bridge.py`）完成。
3. **组合根只做装配。** `app.py` 只负责前缀分发、能力开关与健康汇总，不含业务逻辑。
4. **契约不变。** Java 侧仍以 `/api/v1/graph`、`/api/v1/deepgraph`、`/api/v1/rag`、
   `/api/v1/fine-tune`、`/weights` 访问，路径、字段、降级语义逐字保持。

## 2. 目录结构

```text
ai-engine/
├─ src/aicourse_ai/
│  ├─ app.py                         # 组合根：前缀分发 + 健康汇总
│  ├─ main.py                        # uvicorn 入口 aicourse_ai.main:app
│  ├─ core/
│  │  └─ paths.py                    # 运行数据目录裁决（唯一事实源）
│  └─ capabilities/
│     ├─ knowledge_graph/            # 课程知识图谱
│     │  ├─ api.py                   # HTTP 路由（15 条）
│     │  ├─ app.py                   # 能力子应用：认证 + 503 信封
│     │  ├─ schemas.py               # 请求/响应模型
│     │  ├─ repository.py            # Neo4j / 内存双实现
│     │  ├─ ipa.py                   # 两阶段知识点抽取
│     │  └─ irem.py                  # 关系分类
│     ├─ retrieval/
│     │  ├─ knowledge_base/          # 课程语料知识库 RAG
│     │  │  ├─ api.py                # 9 条契约端点
│     │  │  ├─ service.py            # 索引、召回、重排、生成编排
│     │  │  ├─ llm.py                # 云端/本地 LLM 传输与可用性状态
│     │  │  ├─ retrieval.py          # BM25 / 向量 / 权限过滤
│     │  │  ├─ chunking.py           # 分块与分词
│     │  │  └─ store.py              # 课程文档持久化
│     │  └─ document_graph/          # 文档图谱 RAG
│     │     ├─ api.py                # 23 条契约端点（含知识库挂载）
│     │     ├─ app.py                # 能力子应用：认证 + 限流 + trace
│     │     ├─ ingest_service.py     # 入库用例：解析→切块→建索引→建图→同步
│     │     ├─ query_service.py      # 检索/问答用例：上下文、图谱、重排、信封
│     │     ├─ pipeline_runtime.py   # 课程管道缓存、惰性重排器、磁盘重建
│     │     ├─ service.py            # LLM 提供方与章节图谱入口
│     │     ├─ graph_repository.py   # 文档图谱 Neo4j 适配
│     │     ├─ runtime.py            # 进程内运行状态
│     │     ├─ rate_limit.py         # 限流与降级工具
│     │     ├─ naming.py             # 文档命名规则
│     │     ├─ kg_bridge.py          # 文档图谱 -> 课程图谱显式桥
│     │     └─ pipeline/             # 离线处理管线
│     │        ├─ chaptering.py      # 章节切分
│     │        ├─ ingestion.py       # 文档解析/切块/入库
│     │        ├─ graph_builder.py   # 图谱构建与图召回
│     │        ├─ retrieval.py       # 向量 + HyDE + 重排
│     │        └─ persistence.py     # FAISS/元数据落盘
│     └─ fine_tuning/                # LoRA 微调
│        ├─ api.py                   # 19 条端点（含 /weights）
│        ├─ app.py                   # 能力子应用：认证 + 损坏降级
│        ├─ service.py               # 数据集、任务、训练、推理
│        ├─ dataset.py               # 样本构建与校验
│        ├─ models.py                # 基座模型解析
│        ├─ storage.py               # 原子写与损坏隔离
│        └─ llm.py                   # Ollama / OpenAI 兼容客户端
├─ tests/                            # 与能力目录镜像
└─ deploy/                           # 镜像与依赖清单
```

## 3. 命名规则

| 旧名 | 新名 | 理由 |
| --- | --- | --- |
| `kg/` | `capabilities/knowledge_graph/` | 能力名写全，避免两个字母的缩写歧义 |
| `finetune/` | `capabilities/fine_tuning/` | 与产品术语一致 |
| `rag/document_graph/` | `capabilities/retrieval/document_graph/` | 检索是能力族，文档图谱是其一种策略 |
| `rag/knowledge_base/` | `capabilities/retrieval/knowledge_base/` | 同上 |
| `routes.py` | `api.py` | 该文件就是能力的 HTTP 边界 |
| `models.py`（KG） | `schemas.py` | 它只含 Pydantic 请求模型，不是领域实体 |
| `store.py`（KG） | `repository.py` | 它承担持久化端口，不是业务服务 |
| `neo4j_handler.py` | `graph_repository.py` | 明确是仓储适配器 |
| `runtime_state.py` | `runtime.py` | 进程内运行状态 |
| `runtime.py` | `rate_limit.py` | 原名过泛，实际职责是限流/降级 |
| `utils/` | `pipeline/` | 去掉垃圾桶目录；管线步骤有明确输入输出 |
| `samples.py` | `dataset.py` | 它负责数据集构建，不只是“样本” |
| `backend.py` | `service.py` | 它是能力服务入口 |

## 4. 依赖规则

- `core` 不 import 任何 capability。
- `capabilities/*/api.py` 可以 import 本能力的 `service`、`schemas`、`repository`；
  不得 import 其它能力的 `api.py`。
- 能力间唯一允许的耦合是 `document_graph/kg_bridge.py`，它显式依赖
  `knowledge_graph.repository` 的公开函数。
- `app.py` 只 import 各能力的 `app` 模块，不 import 其内部实现。
- 禁止新增 `utils`、`common`、`helpers` 这类无边界目录；公共逻辑放 `core`，
  能力内逻辑放对应 capability。

## 5. 运行

```powershell
$env:PYTHONPATH = "ai-engine/src"
python -m uvicorn aicourse_ai.main:app --host 0.0.0.0 --port 8600
```

健康检查：`GET /health`（汇总）或 `GET /api/v1/engine/health`。

## 6. 迁移状态

新引擎与旧 `python-services` **并行存在**。启动器、契约扫描器、脚本入口已切到
`ai-engine/src/aicourse_ai`；旧目录只作为回滚基线，不再参与启动。在全部契约测试、
真实 8600 启动冒烟与 Java 端联调通过前，不删除旧目录。

已完成的拆分：`document_graph` 的管道状态、入库用例、检索/问答用例已从 `api.py`
拆到 `pipeline_runtime.py` / `ingest_service.py` / `query_service.py`。
`knowledge_base/service.py` 与 `fine_tuning/service.py` 仍是较大的能力内核，
下一步按“检索 / 生成 / 数据集 / 训练任务”继续拆，不以搬文件代替拆分。
