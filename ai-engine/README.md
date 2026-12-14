# AI Engine

`ai-engine` 是 AI 助教平台唯一在用的 Python 引擎。旧 `python-services` 的多目录布局已于 2026-12-14 删除。
用**一个进程、一个端口、三个能力切片**承载全部 AI 能力，HTTP 契约保持不变。

## 1. 设计目标

1. **按能力切开，不按技术层堆文件。** 每个 AI 能力拥有自己的路由、服务、仓储与管线；
   打开一个目录就能看到该能力的完整边界。
2. **能力只有三类。** 知识图谱、检索、LoRA 微调。“文档图谱 RAG”不是第四类能力，
   而是检索能力内部的一种策略；运行壳（进程/端口/前缀分发）也不是能力。
3. **依赖方向单向。** `组合根 -> capability app -> capability api -> service -> core`；
   能力之间不互相 import，跨能力协作只走显式桥接模块（`docgraph/kg_bridge.py`）。
4. **组合根只做装配。** `app.py` 只负责前缀分发、能力开关与健康汇总，不含业务逻辑；
   三个能力的内部认证与未处理异常信封统一在 `core/http.py`，检索的限流/trace 只在
   `retrieval/app.py` 装配一次。
5. **契约不变。** Java 侧仍以 `/api/v1/graph`、`/api/v1/rag`、`/api/v1/deepgraph`、
   `/api/v1/fine-tune`、`/weights` 访问，路径、字段、降级语义逐字保持。

## 2. 目录结构

```text
ai-engine/
├─ src/aicourse_ai/
│  ├─ app.py                         # 组合根：前缀分发 + 健康汇总
│  ├─ main.py                        # uvicorn 入口 aicourse_ai.main:app
│  ├─ core/
│  │  ├─ paths.py                    # 运行数据目录裁决（唯一事实源）
│  │  └─ http.py                     # 三能力共享：内部认证 / 健康豁免 / 503 信封
│  ├─ knowledge_graph/               # 能力 1：课程知识图谱
│  │  ├─ api.py
│  │  ├─ app.py
│  │  ├─ schemas.py
│  │  ├─ repository.py               # Neo4j / 内存双实现
│  │  ├─ ipa.py                      # 两阶段知识点抽取
│  │  └─ irem.py                     # 关系分类
│  ├─ retrieval/                     # 能力 2：检索（一个能力，两种策略）
│  │  ├─ api.py                      # 只汇总路由，不装配中间件
│  │  ├─ app.py                      # 唯一一次装配：限流 / trace / 信封（认证走 core/http）
│  │  ├─ rate_limit.py               # 能力级：限流、身份/追踪透传与降级信封
│  │  ├─ kernel/                     # 两种策略共用的检索内核
│  │  │  ├─ source.py                # Chunk/SearchHit、来源适配与权限过滤
│  │  │  ├─ chunking.py              # 分块与 BM25 分词（参数区分策略）
│  │  │  ├─ embedding.py             # EmbeddingSpec、模型缓存、统一编码
│  │  │  ├─ ranking.py               # BM25/向量召回、加权 RRF、CrossEncoder
│  │  │  ├─ index.py                 # HybridIndex、统一快照、存量 FAISS 适配
│  │  │  └─ search.py                # 权限→双路召回→融合→重排编排
│  │  ├─ corpus/                     # 策略 A：课程语料检索（/api/v1/rag）
│  │  │  ├─ api.py
│  │  │  ├─ service.py               # 纯门面重导出（唯一实现：下面各用例模块）
│  │  │  ├─ settings.py              # 环境开关、模型名、可选依赖可用性
│  │  │  ├─ embedding.py             # 向量模型接入与批量编码
│  │  │  ├─ index_runtime.py         # 建索引/课程热缓存/清理
│  │  │  ├─ rerank.py                # Cross-Encoder 重排与降级
│  │  │  ├─ hyde.py                  # 假设答案生成、缓存与熔断
│  │  │  ├─ search.py                # 白名单→双路召回→融合→重排
│  │  │  ├─ generation.py            # LLM/抽取式/UNAVAILABLE 三态生成
│  │  │  ├─ graph.py                 # GraphRAG 增强召回
│  │  │  ├─ llm.py                   # 云端/本地 LLM 传输与可用性状态
│  │  │  ├─ retrieval.py             # 兼容出口，实现在 kernel
│  │  │  ├─ chunking.py
│  │  │  └─ store.py                 # 课程文档持久化
│  │  └─ docgraph/                   # 策略 B：文档图增强检索（/api/v1/deepgraph）
│  │     ├─ api.py
│  │     ├─ ingest_service.py        # 入库用例：解析→切块→建索引→建图→同步
│  │     ├─ query_service.py         # 检索/问答用例：上下文、图谱、重排、信封
│  │     ├─ pipeline_cache.py          # 课程管道缓存、惰性重排器、磁盘重建
│  │     ├─ generation.py             # LLM 提供方、实体抽取与章节图谱入口
│  │     ├─ graph_repository.py      # 文档图谱 Neo4j 适配
│  │     ├─ state.py                 # 进程内运行态（检索开关与当前课程）
│  │     ├─ state_sync.py            # 运行态串行写入与请求开关应用
│  │     ├─ naming.py                # 文档命名规则
│  │     ├─ kg_bridge.py             # 文档图谱 -> 课程图谱显式桥
│  │     └─ pipeline/                # 离线处理管线
│  │        ├─ chaptering.py
│  │        ├─ ingestion.py
│  │        ├─ graph_builder.py
│  │        ├─ retrieval.py
│  │        └─ persistence.py
│  └─ fine_tuning/                   # 能力 3：LoRA 微调
│     ├─ api.py                      # HTTP 契约（§37 八条 + 数据集/语料附加六条）
│     ├─ app.py                      # 子应用装配（共享 HTTP 边界）
│     ├─ service.py                  # 用例门面：只重导出，不持有实现
│     ├─ config.py                   # 配置校验、基座别名、重依赖可用性
│     ├─ state.py                    # 数据集/任务表、按天序号、模型缓存、取消标志
│     ├─ corpus.py                   # 讲义语料回落链与清单
│     ├─ datasets.py                 # 数据集创建/派生/读取/删除
│     ├─ tasks.py                    # 任务状态机、进度、取消
│     ├─ training.py                 # 同步训练体与后台线程
│     ├─ inference.py                # adapter 推理与缓存键
│     ├─ artifacts.py                # 权重打包与下载元数据
│     ├─ errors.py                   # 存储/模型/配置三类可识别错误
│     ├─ samples.py                  # 指令样本构建与校验
│     ├─ models.py                   # 基座缓存探测与本地快照加载
│     ├─ storage.py                  # 原子写与损坏隔离
│     └─ llm.py                      # 推理 provider 选择与外部传输
├─ tests/                            # 与能力目录镜像
└─ deploy/                           # 镜像与依赖清单
```

## 3. 命名规则

| 旧名 | 新名 | 理由 |
| --- | --- | --- |
| `kg/` | `knowledge_graph/` | 能力名写全，避免两字母缩写的歧义 |
| `finetune/` | `fine_tuning/` | 与产品术语一致 |
| `rag/document_graph/` | `retrieval/docgraph/` | 它是检索的一种策略；`docgraph` 与 `knowledge_graph` 明确区分 |
| `rag/knowledge_base/` | `retrieval/corpus/` | 它是检索的语料策略，不是“第二个知识库” |
| 两个 RAG 子应用 | `retrieval/{api,app}.py` | 同一能力只装配一次中间件 |
| `capabilities/` 伞层 | 删除，直接 `<域>/` | 对所有子项都成立的名字不提供区分信息（规范 §5.4-2） |
| `routes.py` | `api.py` | 该文件就是能力的 HTTP 边界 |
| `models.py`（KG） | `schemas.py` | 只含请求/响应模型，不是领域实体 |
| `store.py`（KG） | `repository.py` | 它承担持久化端口，不是业务服务 |
| `neo4j_handler.py` | `graph_repository.py` | 明确是仓储适配器 |
| `runtime_state.py` | `state.py` | 进程内运行态；`runtime` 过泛，`state` 即其唯一职责 |
| `runtime.py` | `rate_limit.py` | 原名过泛，实际职责是认证/限流/降级 |
| `utils/` | `pipeline/` | 去掉垃圾桶目录；管线步骤有明确输入输出 |
| `dataset.py` | `samples.py` | 只做训练样本的构建与校验，不承担数据集目录管理 |
| `backend.py` | `service.py` → `generation.py` | 后一轮按职责再次收窄：它是生成层（LLM/实体/章节图谱），不是通用服务 |
| `session_state.py` | `state_sync.py` | 不是 Streamlit 会话，只是进程内状态的串行同步 |
| `pipeline_runtime.py` | `pipeline_cache.py` | 实际只持有课程管道缓存与惰性重排器 |

## 4. 依赖规则

- `core` 不 import 任何能力域。
- `<能力>/api.py` 可以 import 本能力的 `service`、`schemas`、`repository`；
  不得 import 其它能力的 `api.py`。
- 能力间唯一允许的耦合是 `retrieval/docgraph/kg_bridge.py`，它显式依赖
  `knowledge_graph.repository` 的公开函数。
- `retrieval/corpus` 与 `retrieval/docgraph` 是同一能力下的策略分区，不得各自再创建
  FastAPI 应用或重复装配认证/限流中间件。
- `app.py` 只 import 各能力的 `app` 模块，不 import 其内部实现。
- 顶层只允许 `app.py` / `main.py` / `core` / `knowledge_graph` / `retrieval` / `fine_tuning`；
  禁止再长出 `capabilities` 伞层、`utils`、`common`、`helpers` 这类无边界目录。

## 5. 运行

本地解释器固定为 `ai-engine/.venv`（启动器只认这一个候选，缺失时如实告警）。
本机重依赖已装在系统 Python 3.11，venv 用 `--system-site-packages` 复用，避免再复制数 GB 的
torch/faiss；换机器或生产镜像按 `deploy/requirements/all.txt` 全量安装。

```powershell
python -m venv --system-site-packages ai-engine\.venv   # 已有重依赖的本机
# 全新环境：python -m venv ai-engine\.venv; ai-engine\.venv\Scripts\pip install -r ai-engine\deploy\requirements\all.txt
$env:PYTHONPATH = "ai-engine/src"
ai-engine\.venv\Scripts\python.exe -m uvicorn aicourse_ai.main:app --host 0.0.0.0 --port 8600
```

健康检查：`GET /health`（汇总，`kg` / `retrieval` / `ft` 三项）。

## 6. 迁移状态（已完成，2026-12-14）

旧 `python-services` 已删除，启动器、契约扫描器、脚本入口、Compose 与文档全部指向
`ai-engine/`；运行数据已迁入 `data/aicourse-platform/engine/{knowledge_base,document_graph,fine_tuning}`。
仓库不再保留回滚目录，守卫 `scripts/tests/test_python_engine_package_boundaries.py`
会直接判红。

已完成的结构动作：

- 检索从两个平级能力归并为一个能力（`retrieval`），两种策略是 `corpus` 与 `docgraph`；
- 两种策略的检索内核（`retrieval/kernel/`）已统一：`Chunk` 来源模型、分块与 BM25
  分词、嵌入提供方与模型缓存、BM25/向量召回、加权 RRF、CrossEncoder、`HybridIndex`
  与 `search_index` 编排都只有一份实现；策略差异只剩参数与开关（分块尺寸/分隔符、
  嵌入模型、融合权重 `1/1` 或 `0.4/0.6`、重排模型、检索标签）。
- 物理索引保留兼容：语料策略继续可读 `chunks.json + index.faiss`，新写入同时落统一
  快照 `chunks.json + vectors.npy + meta.json`；文档图谱继续可读 LangChain FAISS
  目录，并在内存中重建为 `HybridIndex`。这些是存量数据适配器，不是第二套算法。
- `docgraph` 的管道缓存、入库用例、检索/问答用例、生成层与运行态已从 `api.py` 拆到
  `pipeline_cache.py` / `ingest_service.py` / `query_service.py` / `generation.py` /
  `state.py` + `state_sync.py`；
- 语料策略的 LLM 传输已从通用服务拆到 `llm.py`；
- `fine_tuning/service.py` 已按用例拆开：配置/依赖、状态表、语料来源、数据集、任务状态机、
  训练、推理、权重导出各自独立；`service.py` 只剩门面重导出，HTTP 契约与公开函数不变。
  门面不保留不会传导的私有别名，测试补丁面落到实现模块（`state._today_str` /
  `corpus.corpus_dir_or_none` / `config.engine_available`）。`scripts/tests` 的包边界守卫
  会拒绝实现重新长回 `service.py`，也拒绝实现模块反向依赖门面。
- 文档图谱检索已贯通 `document_names` 白名单：HTTP 字段 → `query_service` 映射为内部文档名
  → `retrieve_documents` 与统一内核；空列表 fail-closed，旧的单数 `document_name` 继续兼容。
- 三个能力子应用共用的内部认证、健康探针豁免与未处理异常 503 信封已收口到 `core/http.py`；
  微调子应用此前缺失通用异常兜底，现与 KG/检索一致，不再把裸 500 交给 Java 侧重试。
- 语料检索的 842 行单体服务已按用例拆开：`settings`（配置/依赖）、`embedding`（模型与编码）、
  `index_runtime`（索引生命周期与课程热缓存）、`rerank`、`hyde`、`search`、`generation`、`graph`、
  `llm`；`service.py` 只做门面重导出与 `reset_store` 编排。包边界守卫同样拒绝实现长回门面。

尚未完成、需后续批次：

- 文档图谱节点/关系管理 API 尚未提供（蓝图只改会话内存，不可照搬）。
