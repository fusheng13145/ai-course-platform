# AI 引擎能力清单与重构判断

> 目的：在改结构之前先回答“哪些功能必须保留、哪些实现只是参考、哪些看起来是功能其实是演示壳”。
> 两个参考目录只作为功能来源，不作为“实现正确”的证据：
> - `python-services/`（**已于 2026-12-14 删除**）：迁移前平台引擎，功能契约以它和 Java `ContractPaths` 为准。
> - `DeepSeek-RAG-Chatbot-main/`：文档图谱 RAG 的产品原型，提供交互与算法参考。
>
> 新实现根：`ai-engine/`。

## 1. 判断原则

1. **先列能力，再谈模块。** 文件、类、函数名都可以改；用户能感知的能力不能丢。
2. **区分“能力”与“演示壳”。** 只在 Streamlit 会话里生效、刷新即丢的操作不算已交付能力；
   要保留就按可持久化、可审计的语义重做，不能把 demo 当契约。
3. **区分“平台职责”与“引擎职责”。** 上传按钮、图谱画布、页面布局属于 Vue 前端；
   解析、索引、召回、图谱构建、权限过滤、降级信封属于 Python 引擎。
4. **算法可复用，边界必须重写。** 已验收的检索/抽取算法是资产；`utils/`、全局可变状态、
   路由文件里写业务流程是债务。重写的是边界、依赖方向、状态所有权和错误契约。
5. **不保留伪能力。** 例如“温度滑块保存了但没传给模型”“图谱编辑只改内存不落盘”，
   要么补成真能力，要么明确不纳入能力基线，不能继续对外宣称。

## 2. 能力矩阵

| 能力 | 蓝图 `DeepSeek-RAG-Chatbot` | 现行 `python-services` | 新 `ai-engine` | 判断 |
| --- | --- | --- | --- | --- |
| PDF/DOCX/TXT 解析与上传 | 有（Streamlit 多文件） | 有（`ingest-file` 单文件，Java 可循环） | 有（`pipeline/ingestion.py`） | 保留；多文件由调用方循环，避免引擎内长事务 |
| 章节切分 / 层次大纲 | 有 | 有 | 有（`pipeline/chaptering.py`） | 保留 |
| 全局图谱构建 | 有（抽样） | 有 | 有（`pipeline/graph_builder.py`） | 保留；构建耗时与抽样策略需可配置 |
| 章节图谱构建 | 有（按需） | 有 | 有 | 保留 |
| 向量索引 FAISS + BM25 | 有 | 有 | 有 | 保留 |
| HyDE / GraphRAG / 重排开关 | 有 | 有 | 有 | 保留；开关必须真实生效 |
| 四种回答模式 | 有 | 有 | 有 | 保留 |
| 引用来源 / 完整 Prompt | 有 | 有（`sources` / `llm_prompt`） | 有 | 保留 |
| 学习路径 | 有 | 有 | 有 | 保留 |
| 文档列表 / 删除 / 持久化 | 有 | 有 | 有 | 保留；删除必须同时清索引与图谱 |
| 图谱节点/关系管理 | 有，但只改 Streamlit 内存，未持久化 | 课程图谱有 CRUD；文档图谱无 | **待补** | 不能照搬 demo；若要保留，必须落盘 + 清管道缓存 + 审计 |
| Streamlit 页面 | 有 | 无 | 无 | 不移植；由 Vue 前端承担 |
| 课程知识图谱 CRUD / 路径规划 | 无 | 有 | 有 | 保留 |
| 知识点 IPA / IREM 抽取 | 无 | 有 | 有 | 保留 |
| LoRA 数据集 / 训练 / 推理 / 导出 | 无 | 有 | 有 | 保留 |
| 权限过滤（班级/文档白名单） | 无 | 有 | 有 | 保留；这是平台化必需，不是加分项 |
| 503 降级信封 / 内部认证 / 限流 | 无 | 有 | 有 | 保留 |
| 多课程 / 跨课程检索 | 无 | 部分（课程隔离） | 课程隔离 | 保留单课边界；跨课程是后续显式开关，不做默认自由推理 |

## 3. 参考实现中的问题（不照搬）

| 现象 | 根因 | 新实现的处理 |
| --- | --- | --- |
| 图谱编辑只改 `networkx` 对象，刷新后丢失 | 交互层直接操作会话对象，没有仓储写入 | 若补图谱管理，必须通过 repository 持久化并失效检索管道 |
| “温度”滑块保存但问答未使用 | UI 状态与生成调用未接线 | 不把该滑块当能力；需要时把参数纳入请求契约并测试 |
| 多个 `utils/` 文件互相 import，入口即执行 | 没有依赖方向，模块兼做配置/IO/算法 | 按 `pipeline/`、`service.py`、`repository.py` 分层 |
| 单文件几千行，路由内做业务 | 传输层与用例层混合 | 路由只做校验/映射；用例在 capability service |
| 进程级可变 `STATE`、`_PIPELINES` 被多处直接改 | 没有运行时上下文所有权 | 逐步收敛到显式 runtime 对象；本批先保证行为与锁语义不变 |
| 旧目录与包内实现并存 | 迁移期兼容层没有退出条件 | 新根 `ai-engine` 为唯一实现；旧 `python-services` 已删除（2026-12-14） |

## 4. 本批范围与缺口

**本批必须完成**：新根、三类能力可导入（检索含语料/图增强两种策略）、全部 HTTP 契约一致、全量测试通过、启动器切到新入口。

**本批明确不做**（后续批次已完成旧目录删除、数据迁移与全栈联调）：重写检索/抽取算法；新增文档图谱编辑 API；删除旧目录；迁移历史数据文件。

**已识别、需后续批次补齐**：
1. 文档图谱节点/关系管理 API（若产品确认需要；蓝图只改会话内存，未持久化，不能直接照搬）。
2. `fine_tuning/service.py` 的用例拆分已在 N7 完成：配置/依赖、状态表、语料来源、数据集、
   任务状态机、训练、推理、权重导出各自独立，`service.py` 只做门面重导出；语料策略（`corpus`）
   已在 N11 按用例拆为 `settings` / `embedding` / `index_runtime` / `rerank` / `hyde` / `search` /
   `generation` / `graph`，`llm.py` 继续只负责传输与可用性，`service.py` 只做门面重导出。
3. 多文件上传的批量事务边界与失败补偿。

**本批已完成的结构动作**：检索归并为一个能力（`retrieval`，策略分为 `corpus` / `docgraph`），
`docgraph/api.py` 的管道缓存收敛到 `pipeline_cache.py`，运行态拆为 `state.py` + `state_sync.py`，
生成层拆到 `generation.py`，入库与检索/问答用例分别拆到
`ingest_service.py`、`query_service.py`；路由只保留传输校验与响应组装。
两种策略的检索内核已收敛到 `retrieval/kernel/`：`Chunk` 来源、分块/分词、嵌入、
BM25/向量召回、加权 RRF、CrossEncoder、`HybridIndex` 与 `search_index` 只有一份实现，
策略差异只剩参数与开关；存量 `chunks.json + index.faiss` 与 LangChain FAISS 目录作为
只读适配器保留，新写入支持统一快照 `chunks.json + vectors.npy + meta.json`。
已被机械守卫 `scripts/tests/test_python_engine_package_boundaries.py` 锁定，防止状态重新长回路由；
同一守卫也锁定 `fine_tuning/service.py` 与 `retrieval/corpus/service.py` 只能做门面重导出，
实现模块不得反向依赖门面。

**仍需后续批次补齐**：文档图谱节点/关系管理 API。文档图谱检索的 `document_names`
白名单已在 N8 贯通 HTTP 契约与统一内核（空列表 fail-closed，旧单数 `document_name` 兼容）。

## 5. 验收口径

- 路由集合与旧实现逐项一致（`/api/v1/rag` 9 条 + `/api/v1/deepgraph` 10 条）。
- `ai-engine/tests` 全绿，且用例数不少于旧套件。
- 真实启动三能力 `ready`，`/api/v1/graph/health`、`/api/v1/rag/documents`、`/api/v1/deepgraph/documents` 能读到存量数据。
- Java 契约扫描 28/28，快照漂移 0。
- 不把“目录变了”当成重构完成；以能力矩阵中的“保留”项逐条对照。
