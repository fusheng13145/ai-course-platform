# Python AI Engine

本目录是 AI Course Platform 的 Python 引擎。包化迁移 P0–P9 与旧目录清理 C1–C4 已完成：运行实现全部在 `src/aicourse_engine/`，旧顶层目录只保留既有 `.venv` 与运行数据，不再有兼容 wrapper；结构、行为基线与验收见 [`docs/系统架构设计.md`](../docs/系统架构设计.md) §7。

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
cd python-services\src
python -m uvicorn aicourse_engine.runtime.hub:app --host 127.0.0.1 --port 8600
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
| `deploy/` | 镜像构建面：`Dockerfile.hub` + `requirements/`（`hub.txt` 用 `-r` 引用同目录五份清单） |
| `src/aicourse_engine/data_paths.py` | 运行数据目录唯一裁决入口（显式变量 > 统一根 > 包内 data > 旧目录回退） |
| `src/aicourse_engine/kg/` | 课程知识图谱（`app.py` 装配、`routes.py` 路由、`models.py` DTO、`store.py` 存储、`ipa.py`/`irem.py` 抽取） |
| `src/aicourse_engine/finetune/` | LoRA 微调（`app.py` 装配、`routes.py` 路由、`schemas.py` DTO、`engine.py` 训练/推理、`samples.py`/`storage.py`/`models.py` 支撑） |
| `src/aicourse_engine/rag/document_graph/` | DeepGraph 文档图谱 RAG（`app.py` 装配、`routes.py` 路由、`schemas.py` 请求模型、`runtime.py` 运行态/限流、`kg_bridge.py` 课程图谱桥接、`naming.py` 文档名规范、`startup.py` 启动适配，以及生成层/配置/Neo4j 存储/`utils/`） |
| `src/aicourse_engine/rag/knowledge_base/` | 课程知识库 RAG（`routes.py` 端点、`engine.py` 混合检索/HyDE/重排/生成、`store.py` 文档与索引元数据持久化、`retrieval.py`、`chunking.py`） |
| `src/aicourse_engine/runtime/` | EngineHub 组合根（前缀分发、健康聚合、lifespan） |
| `tests/` | 统一引擎测试树（`kg/`、`deepgraph/`、`finetune/`、`hub/`，全部从 `aicourse_engine` 导入） |
| `kg_service/`、`fine_tune_service/`、`deepgraph_rag/` | **只剩既有 `.venv` 与运行数据**；Python wrapper、Dockerfile、requirements 已删除，不再参与启动 |

## 迁移目标

```text
python-services/
├─ deploy/            # Dockerfile.hub + requirements/
└─ src/aicourse_engine/
   ├─ data_paths.py   # 运行数据目录裁决
   ├─ kg/             # 课程知识图谱
   ├─ rag/            # RAG：document_graph + knowledge_base
   ├─ finetune/       # LoRA
   └─ runtime/        # EngineHub 组合根
```

C1–C4 已完成：旧目录不再保留兼容入口；每个阶段必须保持 HTTP 契约、降级语义、数据路径与测试读数不变。不要在新代码里继续使用 `sys.path.insert` 或裸模块名导入。

**命名约定**：`app.py` 只做 FastAPI 装配（中间件、异常信封、`include_router`）；`routes.py` 只放 `APIRouter` 端点；`schemas.py` 放请求/响应模型；`engine.py` 放计算主链；`store.py` 放持久化；`runtime.py` 放进程级状态与限流。`api.py` 仅作为旧导入兼容别名，不再写新实现。

结构边界由 `scripts/tests/test_python_engine_package_boundaries.py` 钉住：旧入口必须不存在、包内不得反向 import 旧顶层目录、Hub 路由必须指向 `aicourse_engine.*`。

## 数据目录

统一裁决入口是 `src/aicourse_engine/data_paths.py`，优先级从高到低：

1. 能力级环境变量：`RAG_DATA_DIR` / `DG_DATA_DIR`（兼容 `DEEPGRAPH_DATA_DIR`）/ `FT_DATA_DIR`；
2. `AICOURSE_ENGINE_DATA_DIR` 统一根 + 子目录 `knowledge` / `deepgraph` / `finetune`；
3. `python-services/data/<能力>`（目录已存在时）；
4. 旧目录兼容回退：`deepgraph_rag/data/knowledge`、`deepgraph_rag/data`、`fine_tune_service/data`。

存量数据仍在旧目录时**不会自动搬迁**，服务继续读旧路径；要切统一布局，设置
`AICOURSE_ENGINE_DATA_DIR` 并在停机窗口把旧目录内容拷入对应子目录。项目路径含非 ASCII 时，
DeepGraph 仍会把 FAISS 数据重定位到 `%USERPROFILE%\.aicourse-platform\deepgraph_rag`；
这是既有兼容行为，不要删除。
