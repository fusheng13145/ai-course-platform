# Python AI Engine

本目录是 AI Course Platform 的 Python 引擎。当前代码仍是历史服务布局；包化迁移进行中，目标结构、行为基线与阶段验收见 [`docs/系统架构设计.md`](../docs/系统架构设计.md) §7。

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
| `engine_hub/` | 单进程、单端口分发器 |
| `kg_service/` | 课程知识图谱 |
| `deepgraph_rag/` | 文档图谱 RAG + 课程知识库 RAG |
| `fine_tune_service/` | LoRA 微调 |

## 迁移目标

```text
src/aicourse_engine/
├─ kg/          # 课程知识图谱
├─ rag/         # RAG：document_graph + knowledge_base
├─ finetune/    # LoRA
└─ runtime/     # EngineHub 组合根
```

迁移期间旧目录保留；每个阶段必须保持 HTTP 契约、降级语义、数据路径与测试读数不变。不要在新代码里继续使用 `sys.path.insert` 或裸模块名导入。

## 数据目录

- 知识库：`deepgraph_rag/data/knowledge/`（`RAG_DATA_DIR` 可覆盖）
- 文档图谱：`deepgraph_rag/data/`（`DG_DATA_DIR` 可覆盖）
- 微调：`fine_tune_service/data/`（`FT_DATA_DIR` 可覆盖）

项目路径含非 ASCII 时，DeepGraph 会把 FAISS 数据重定位到 `%USERPROFILE%\.aicourse-platform\deepgraph_rag`；这是既有兼容行为，不要删除。
