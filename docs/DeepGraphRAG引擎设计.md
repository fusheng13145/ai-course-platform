# DeepGraph 文档图谱 RAG 引擎设计

> 适用代码：`python-services/deepgraph_rag/`（FastAPI，由 EngineHub :8600 承载）
> 最后更新：2026-12-03

## 1. 定位与边界

文档图谱引擎面向**整篇课程文档**（PDF / DOCX / TXT）做检索增强，与知识点语料 RAG
（`/api/v1/rag/*`，9 个端点，同进程承载）互补：

| 维度 | 知识点语料 RAG | 文档图谱 RAG（本文） |
| --- | --- | --- |
| 语料 | 结构化知识点语料（`scripts/rag_corpus.json` 重放） | 课程原始文档全文入库 |
| 召回 | BM25 + 向量 + RRF + HyDE + 重排 | FAISS + BM25 混合召回 + 图关系召回 + 重排 |
| 图谱 | 课程 `knowledge_points` / `knowledge_point_relations` | Neo4j 文档三元组图（章/节/概念） |
| 在问答链中的位置 | 主检索源（8002 口径） | 第二检索源，结果合并后共同接地 |

引擎不改变平台主链的可用性边界：未启用、未启动、无索引或依赖缺失时一律返回
HTTP 503 + `mode=UNAVAILABLE`，由 Java 侧 `engineReady()` 判定后静默跳过，
问答继续走知识点语料 + 知识图谱接地。

## 2. 模块分层

| 模块 | 职责 |
| --- | --- |
| `api_server.py` | FastAPI 契约面：路由、`X-Internal-Key` 校验、请求校验、503 降级映射 |
| `runtime_state.py` | 进程内运行态（检索开关、最近一次管道状态），替代任何 UI 会话状态 |
| `config.py` | 只读环境变量；Neo4j 未配置时明确判定为不可用，不内置口令回退值 |
| `backend.py` | 生成层：LLM 调用、实体抽取、章节图谱入口、供应商健康信息 |
| `neo4j_handler.py` | 图存储：三元组入库、按来源清理、实体上下文、学习路径 |
| `utils/doc_handler.py` | 文档接入流水线：解析 → 切块 → 向量化 → 索引 → 图谱 |
| `utils/persistence.py` | 落盘：原文、FAISS 索引、章节切分、全局图谱；读取容错 |
| `utils/build_graph.py` | 层次大纲、全局概念图、章节三元组抽取、图内召回 |
| `utils/retriever_pipeline.py` | 混合检索：HyDE → BM25+FAISS → 图召回 → Cross-Encoder 重排 |
| `knowledge_api.py` / `knowledge_engine.py` | 知识点语料 9 端点与检索引擎（同进程） |

## 3. 契约面（`/api/v1/deepgraph`）

| 方法与路径 | 用途 |
| --- | --- |
| `GET /health` | 供应商、Neo4j 连通性、嵌入模型、重排模型 |
| `POST /ingest` | 课程文档入库（按 `course{courseId}_` 命名空间隔离） |
| `GET /documents` | 已入库文档列表 |
| `DELETE /documents` | 按文档名删除索引与图谱数据 |
| `POST /retrieve` | 混合检索，返回片段、分数与图上下文 |
| `POST /qa` | 检索 + 生成，返回答案、引用来源与提示词 |
| `POST /chapter-graph` | 章节三元组抽取，并同步课程图谱 |
| `GET /course-graph` | 聚合某文档全部章节图谱与层次大纲 |
| `POST /learning-path` | 基于 Neo4j 反向追溯的学习路径 |

Java 侧对应 `com.aicourse.integration.deepgraph`（契约接口 + HTTP 实现 + 禁用占位），
治理入口在 `/api/rag/deepgraph/*`（教师/管理员写、课程 ACL 读）。

## 4. 检索链路

1. **入库**：解析文档 → 500/100 切块 → 嵌入（默认 `nomic-embed-text`，768 维）→
   FAISS 持久化 + BM25 语料重建 → 章/节层次树 → 章节图谱。
2. **查询扩展**：可选 HyDE，由生成模型先写假设答案再取其向量；模型不可用时直接用原问题。
3. **混合召回**：BM25（关键词）与 FAISS（向量）双路合并，权重 0.4 / 0.6。
4. **图召回**：按查询实体在 Neo4j 中取一跳关系文本，补充上下文。
5. **重排**：Cross-Encoder 打分后重排；模型未加载时保持召回顺序。
6. **生成**：`/qa` 把检索上下文组装进提示词，返回答案与逐条来源。

## 5. 图谱模型与幂等

- 节点：`(:Concept {name, source_doc})`；章节节点由层次树桥接写入课程图谱。
- 关系：`:RELATED {label, graph_type, source_doc}`，一个来源一次 `MERGE`，重复入库不增生。
- 章节抽取：LLM 三元组优先，模型不可用时退回句式模板 + 名词短语共现，保证“有图可查”。
- 每条边保留 `source_chunks` 溯源，平台侧同步课程图谱时可给出证据句。
- `POST /rag/deepgraph/course-graph/sync`（Java）按 `(courseId, name)` 与
  `(source, target, type)` 幂等落库 MySQL，可安全重放。

## 6. 降级语义

- 引擎不可用：HTTP 503，响应体 `code=503`、`mode=UNAVAILABLE`，不返回伪造的成功结果。
- Java 合并层：知识库证据在前，DeepGraph 结果去重后补充，合并上限 5 条；第二引擎异常一律跳过。
- 索引缺失 / 文档未入库：`/retrieve`、`/qa` 明确报不可用，不编造引用来源。
- Neo4j 未配置：图相关端点降级，检索仍可走 FAISS + BM25。

## 7. 配置项

| 变量 | 说明 |
| --- | --- |
| `DG_RAG_ENABLED` | Java 侧是否启用第二检索源（默认 false） |
| `DG_RAG_BASE_URL` | 引擎基址（默认 `http://localhost:8600`，EngineHub 单口） |
| `DG_DATA_DIR` | 落盘目录；未设置时用包内 `data/` |
| `DG_EMBED_BATCH` | 嵌入批大小（教材级文档默认 32，避免单请求过大） |
| `EMBEDDING_PROVIDER` | `ollama` / `openai` 兼容接口 |
| `LLM_PROVIDER` / `DEEPSEEK_*` / `OLLAMA_API_URL` | 生成层供应商与地址 |
| `NEO4J_URI` / `NEO4J_USER` / `NEO4J_PASSWORD` | 图库连接；缺省即视为未配置 |
| `INTERNAL_API_KEY` | 服务间 `X-Internal-Key` 校验 |
| `DG_CROSS_ENCODER_MODEL` | 重排模型（默认 `BAAI/bge-reranker-base`） |

## 8. 测试与运维

- `test_deepgraph_contract.py`：契约形状、内部认证、降级语义、参数校验。
- `test_engine_impl.py`：持久化、层次解析、规则三元组、图召回、存储降级、混合检索开关。
- `test_engine_ownership.py`：引擎自包含守卫（不依赖 UI 框架、不内置口令、契约符号齐全）。
- 启动：`scripts/start-engines.py`（EngineHub）或 `scripts/start-all.py`（整套编排，
  hub 能力就绪时自动置 `DG_RAG_ENABLED=true`）。
- 健康：`GET /api/v1/deepgraph/health` 与 Java `/api/rag/deepgraph/health` 双视角核对。
