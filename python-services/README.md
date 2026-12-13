# Python AI Engine

本目录是 AI Course Platform 的 Python 引擎。包化迁移 P0–P7 已完成：运行实现全部在 `src/aicourse_engine/`，旧顶层目录保留为 re-export 兼容入口；结构、行为基线与验收见 [`docs/系统架构设计.md`](../docs/系统架构设计.md) §7。

## 运行

生产只启动 EngineHub 一个 Python 进程：

```bat
start.bat backend
```

只查看状态：

```bat
start.bat status
```

手工启动：

```powershell
cd python-services\engine_hub
python -m uvicorn hub:app --host 127.0.0.1 --port 8600
```

四个能力共用 `:8600`：

| 前缀 | 能力 |
| --- | --- |
| `/api/v1/graph` | 课程知识图谱 |
| `/api/v1/deepgraph` | 文档图谱 RAG |
| `/api/v1/rag` | 课程知识库 RAG |
| `/api/v1/fine-tune` | LoRA 微调 |
| `/weights` | 微调权重下载 |

## 当前目录

| 目录 | 当前职责 |
| --- | --- |
| `engine_hub/` | Hub 兼容入口（只 re-export；生产启动器仍以 `hub:app` 兼容旧命令） |
| `src/aicourse_engine/kg/` | 课程知识图谱实现 |
| `src/aicourse_engine/finetune/` | LoRA 实现（`api.py` 契约层，`engine.py` 训练/推理，`samples.py`/`storage.py`/`models.py` 支撑） |
| `src/aicourse_engine/rag/document_graph/` | DeepGraph 核心与 FastAPI 入口（`api.py`、生成层、配置、Neo4j 存储、`utils/` 建图/解析/检索） |
| `src/aicourse_engine/rag/knowledge_base/` | 课程知识库 RAG（`api.py` 端点、`engine.py` 混合检索/HyDE/重排/生成、`retrieval.py`、`chunking.py`） |
| `src/aicourse_engine/runtime/` | EngineHub 组合根（前缀分发、健康聚合、lifespan） |
| `kg_service/` | KG 兼容入口（只 re-export） |
| `fine_tune_service/` | 微调兼容入口（只 re-export） |
| `engine_hub/` | Hub 兼容入口（只 re-export） |
| `deepgraph_rag/` | DeepGraph/知识库兼容入口 + 既有测试与数据目录 |

## 迁移目标

```text
src/aicourse_engine/
├─ kg/          # 课程知识图谱
├─ rag/         # RAG：document_graph + knowledge_base
├─ finetune/    # LoRA
└─ runtime/     # EngineHub 组合根
```

迁移期间旧目录保留；每个阶段必须保持 HTTP 契约、降级语义、数据路径与测试读数不变。不要在新代码里继续使用 `sys.path.insert` 或裸模块名导入。

结构边界由 `scripts/tests/test_python_engine_package_boundaries.py` 钉住：旧入口必须是薄 wrapper、包内不得反向 import 旧顶层目录、Hub 路由必须指向 `aicourse_engine.*`。

## 数据目录

- 知识库：`deepgraph_rag/data/knowledge/`（`RAG_DATA_DIR` 可覆盖）
- 文档图谱：`deepgraph_rag/data/`（`DG_DATA_DIR` 可覆盖）
- 微调：`fine_tune_service/data/`（`FT_DATA_DIR` 可覆盖）

项目路径含非 ASCII 时，DeepGraph 会把 FAISS 数据重定位到 `%USERPROFILE%\.aicourse-platform\deepgraph_rag`；这是既有兼容行为，不要删除。
