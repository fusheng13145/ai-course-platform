"""
DeepGraph RAG 文档图谱服务 · HTTP 路由（``APIRouter``）
========================================================

本模块只定义端点与运行期辅助；FastAPI 应用、认证/限流中间件与异常信封见 ``app.py``。

分层：
- `config.py`        运行配置（只读环境变量，不内置任何凭据）
- `backend.py`       生成层（LLM 调用 / 实体抽取 / 章节图谱入口）
- `neo4j_handler.py` 图谱存储（三元组入库、上下文查询、学习路径）
- `utils/`           文档接入（persistence / doc_handler / build_graph / retriever_pipeline）
- `runtime_state.py` 进程内运行态（替代 Streamlit session_state）
- `..knowledge_base/routes.py` + `..knowledge_base/engine.py` 知识库能力（已并入本服务）

契约端点（降级语义：HTTP 503 + body{code:503, mode:"UNAVAILABLE", error}，绝不自称 ENGINE）：
  GET    /api/v1/deepgraph/health
  POST   /api/v1/deepgraph/ingest        {course_id, document_name, content, build_*?}
  POST   /api/v1/deepgraph/ingest-file    raw body（pdf/docx/txt），query: course_id/document_name
  GET    /api/v1/deepgraph/documents?course_id=&page=&page_size=
  DELETE /api/v1/deepgraph/documents/{document_name}?course_id=
  POST   /api/v1/deepgraph/retrieve      {query, course_id?, top_k, 开关?}
  POST   /api/v1/deepgraph/qa            {question, course_id?, chat_history?, answer_mode?}
  POST   /api/v1/deepgraph/chapter-graph {course_id, document_name, chapter_name?, chapter_text?}
  POST   /api/v1/deepgraph/learning-path {target, course_id?, max_depth?, search_all_sources?}
  GET    /api/v1/deepgraph/course-graph?course_id=&document_name=

Q-03 双引擎收敛后，本服务同时承载知识库端点（实现见 `..knowledge_base/routes.py`，
路径与方法逐项不变，Java 侧只需把 RAG_BASE_URL 指向本服务）：
  GET    /api/v1/rag/health
  POST   /api/v1/rag/ask
  POST   /api/v1/rag/documents      GET/PUT/DELETE /api/v1/rag/documents[...]
  POST   /api/v1/rag/retrieve
  POST   /api/v1/rag/index/build/{courseId}    DELETE /api/v1/rag/index/{courseId}

服务自有环境变量：
  DG_INTERNAL_AUTH_MODE=optional|required   required 且 INTERNAL_API_KEY 空时 503 fail-closed
  DG_RATE_LIMIT_PER_MINUTE=120              0 关闭；按 X-User-Id（缺省回退客户端 IP）滑动窗口
  DG_MAX_UPLOAD_BYTES=52428800              ingest-file 上限
  DG_KG_SYNC=1                              图谱同步到课程图谱（kg_service）的桥接开关
  DG_DATA_DIR=<dir>                         落盘根目录（默认包内 data/）

运行依赖：Ollama（嵌入模型 + HyDE/实体抽取辅助）、Neo4j（图谱，缺失时相关增强
自动降级）、DeepSeek API 或 Ollama 生成模型（AI_PROVIDER 切换）。
"""
from __future__ import annotations

import os
import re
import json
import traceback
from typing import Dict, List, Optional

import requests  # noqa: F401 - 兼容旧测试的 requests 补丁面（kg_bridge 共享同一模块对象）

from fastapi import APIRouter, HTTPException, Query, Request
from fastapi.concurrency import run_in_threadpool

from .naming import (
    course_doc_name as _course_doc_name,
    course_id_from_doc as _course_id_from_doc,
    doc_prefix as _doc_prefix,
    sanitize_doc_name as _sanitize_doc_name,
    source_name_for as _source_name_for,
)
from .runtime import STATE
from .kg_bridge import sync_chapter_graph_to_course_kg
from .startup import bootstrap
from .schemas import (
    ChapterGraphRequest,
    IngestRequest,
    LearningPathRequest,
    QaRequest,
    RetrieveRequest,
)

# ---- 本项目自有引擎（运行面直接调用） ----
try:
    from . import service as chatbot_backend
    from . import config as chatbot_config
    from .graph_repository import neo4j_db
    from .pipeline import persistence
    from .pipeline.graph_builder import retrieve_from_graph
    from .pipeline.ingestion import process_documents
    from .pipeline.retrieval import retrieve_documents
    from .service import get_provider, get_provider_name

    HEAVY_IMPORT_ERRORS: List[str] = []
except Exception as _import_exc:  # 重依赖缺失（CI/瘦环境）：契约端点按降级语义应答
    HEAVY_IMPORT_ERRORS = [f"{type(_import_exc).__name__}: {_import_exc}"]

    class _MissingConfig:
        """瘦环境下 health 仍需读配置名；真实值缺失时给空串，不伪造可用性。"""
        MODEL = ""
        EMBEDDINGS_MODEL = ""
        CROSS_ENCODER_MODEL = ""
        OLLAMA_BASE_URL = ""
        OLLAMA_API_URL = ""
        NEO4J_URI = ""

    class _MissingPersistence:
        GLOBAL_GRAPH_DIR = ""
        DATA_DIR = ""

        @staticmethod
        def load_metadata():
            return {"doc_names": []}

        @staticmethod
        def load_chapters(_name):
            return {}

        @staticmethod
        def get_saved_document_path(_name):
            return None

        @staticmethod
        def safe_hash_name(name):
            return re.sub(r"[^A-Za-z0-9_.-]", "_", name or "document")[:120]

    class _MissingNeo4j:
        class _Driver:
            @staticmethod
            def session():
                raise RuntimeError("neo4j driver unavailable")

        driver = _Driver()

        def __getattr__(self, _item):
            raise RuntimeError("neo4j_handler unavailable")

    def _missing_callable(*_args, **_kwargs):
        raise RuntimeError("RAG 重依赖未安装（" + "；".join(HEAVY_IMPORT_ERRORS) + "）")

    chatbot_backend = _MissingConfig()
    chatbot_config = _MissingConfig()
    neo4j_db = _MissingNeo4j()
    persistence = _MissingPersistence()
    process_documents = _missing_callable
    retrieve_documents = _missing_callable
    get_provider = _missing_callable
    get_provider_name = _missing_callable
    retrieve_from_graph = _missing_callable

router = APIRouter()

bootstrap()


# ---------------- 服务间内部认证 / 身份与追踪透传 / 限流（2026-11-22 阶段 4） ----------------
from .rate_limit import (  # noqa: E402 - 运行期辅助；放在此处便于阅读端点依赖
    INTERNAL_KEY_HEADER,
    TRACE_HEADER,
    USER_HEADER,
    TRACE_ID,
    USER_ID,
    _SESSION_LOCK,
    _RATE_BUCKETS,
    _client_identity,
    _rate_limit_per_minute,
    _rate_limited,
    _max_upload_bytes,
    _sync_session_state,
    _apply_flags,
    _degrade,
)


# 管道缓存、重排器与入库/检索用例分别由独立模块持有；路由不再直接管理进程状态。
from . import ingest_service, pipeline_runtime, query_service  # noqa: E402

MSG_DEEPGRAPH_UNAVAILABLE = "文档图谱 RAG 引擎（deepgraph_rag）未接入或不可用"
ANSWER_MODES = {"向量检索 + 知识图谱", "仅知识图谱", "仅向量检索", "仅大模型自身知识"}


def engine_available() -> bool:
    return not HEAVY_IMPORT_ERRORS


def engine_dep_errors() -> List[str]:
    return list(HEAVY_IMPORT_ERRORS)


# ---------------- 健康检查 ----------------
@router.get("/api/v1/deepgraph/health")
def health():
    provider = ""
    model = ""
    try:
        provider = get_provider() if engine_available() else ""
        model = chatbot_config.MODEL if engine_available() else ""
    except Exception:
        pass
    neo4j_ok = False
    try:
        with neo4j_db.session() as session:
            session.run("RETURN 1")
        neo4j_ok = True
    except Exception:
        neo4j_ok = False
    return {
        "status": "ok",
        "namespace": os.getenv("PROJECT_NAMESPACE", "aicourse-platform"),
        "engine": {
            "available": engine_available(),
            "dep_errors": engine_dep_errors(),
            "provider": provider,
            "provider_detail": (get_provider_name() if engine_available() else ""),
            "model": model,
            "embeddings_model": (chatbot_config.EMBEDDINGS_MODEL if engine_available() else ""),
            "cross_encoder": (chatbot_config.CROSS_ENCODER_MODEL if engine_available() else ""),
            "reranker_loaded": pipeline_runtime.reranker_loaded(),
        },
        "neo4j": {"reachable": neo4j_ok, "uri": chatbot_config.NEO4J_URI},
        "ollama": {"base_url": chatbot_config.OLLAMA_BASE_URL},
        "courses_indexed": sorted(pipeline_runtime.PIPELINES.keys()),
    }


# ---------------- 文档接入（真实 process_documents 全链路） ----------------
@router.post("/api/v1/deepgraph/ingest")
def ingest(req: IngestRequest):
    if not engine_available():
        return _degrade(f"引擎依赖不可用（缺：{'；'.join(engine_dep_errors())}），未处理文档")
    if not req.content.strip():
        return _degrade("文档内容为空，未处理")
    try:
        with _SESSION_LOCK:
            return ingest_service.ingest_document(
                req.course_id, req.document_name, req.content.encode("utf-8"),
                req.build_hierarchical, req.build_global, req.build_chapter,
            )
    except Exception as exc:
        traceback.print_exc()
        return _degrade(f"文档处理失败：{type(exc).__name__}: {exc}")


@router.post("/api/v1/deepgraph/ingest-file")
async def ingest_file(
    request: Request,
    course_id: int = Query(..., ge=1),
    document_name: str = Query(..., min_length=1, max_length=255),
    build_hierarchical: bool = Query(False),
    build_global: bool = Query(False),
    build_chapter: bool = Query(True),
):
    """二进制上传入口（PDF/DOCX/TXT）：只做传输适配，解析仍由原实现 load_single_file 完成。

    使用 raw body 而非 multipart，避免为 multipart 引入额外依赖；
    Java/脚本可用 `Content-Type: application/pdf` 等直接 POST 文件字节。
    """
    if not engine_available():
        return _degrade(f"引擎依赖不可用（缺：{'；'.join(engine_dep_errors())}），未处理文档")
    suffix = os.path.splitext(document_name)[1].lower()
    if suffix not in {".pdf", ".docx", ".txt"}:
        return _degrade("仅支持 PDF/DOCX/TXT（document_name 必须带受支持扩展名）", status=415)
    max_bytes = _max_upload_bytes()
    declared_length = (request.headers.get("content-length") or "").strip()
    if declared_length:
        try:
            if int(declared_length) > max_bytes:
                return _degrade(
                    f"上传文件过大：Content-Length {declared_length} > {max_bytes} bytes",
                    status=413,
                )
        except ValueError:
            return _degrade("Content-Length 非法", status=400)
    try:
        data = await request.body()
    except Exception as exc:
        return _degrade(f"上传体读取失败：{type(exc).__name__}: {exc}", status=400)
    if not data:
        return _degrade("上传内容为空，未处理", status=400)
    if len(data) > max_bytes:
        return _degrade(f"上传文件过大：{len(data)} > {max_bytes} bytes", status=413)
    try:
        return await run_in_threadpool(
            ingest_service.ingest_document_serialized, course_id, document_name, data,
            build_hierarchical, build_global, build_chapter,
        )
    except Exception as exc:
        traceback.print_exc()
        return _degrade(f"文档处理失败：{type(exc).__name__}: {exc}")


# ---------------- 文档列表 / 删除 ----------------
@router.get("/api/v1/deepgraph/documents")
def list_documents(
    course_id: Optional[int] = Query(None),
    page: int = Query(1, ge=1),
    page_size: int = Query(50, ge=1, le=200),
):
    if not engine_available():
        return _degrade(f"引擎依赖不可用（缺：{'；'.join(engine_dep_errors())}）")
    try:
        metadata = persistence.load_metadata()
        names = metadata.get("doc_names", [])
        if course_id is not None:
            names = [n for n in names if n.startswith(_doc_prefix(course_id))]
        items = []
        for name in names:
            chapters = persistence.load_chapters(name) or {}
            graph_path = os.path.join(
                persistence.GLOBAL_GRAPH_DIR,
                f"{persistence.safe_hash_name(name)}_global_graph.json",
            )
            items.append({
                "document_name": name,
                "course_id": _course_id_from_doc(name) if course_id is None else course_id,
                "chapters_count": len(chapters),
                "chapter_names": list(chapters.keys())[:20],
                "has_global_graph": os.path.exists(graph_path),
                "has_faiss_index": persistence.get_saved_document_path(name) is not None,
            })
        total = len(items)
        start = (page - 1) * page_size
        page_items = items[start:start + page_size]
        return {
            "documents": page_items,
            "total": total,
            "page": page,
            "page_size": page_size,
            "has_more": start + page_size < total,
            "mode": "ENGINE",
            "code": 200,
        }
    except Exception as exc:
        return _degrade(f"文档列表读取失败：{type(exc).__name__}: {exc}")


@router.delete("/api/v1/deepgraph/documents/{document_name}")
def delete_document(document_name: str, course_id: Optional[int] = Query(None)):
    if not engine_available():
        return _degrade(f"引擎依赖不可用（缺：{'；'.join(engine_dep_errors())}）")
    saved = persistence.get_saved_document_path(document_name)
    if saved is None:
        raise HTTPException(status_code=404, detail="document not found")
    identity_course = course_id if course_id is not None else _course_id_from_doc(document_name)
    persistence.clear_all_data(document_name)
    try:  # 图谱数据同步清理（neo4j_handler 提供的真实清理方法；best-effort）
        neo4j_db.clear_source_data(document_name)
    except Exception as exc:
        print(f"[deepgraph] Neo4j 清理失败（继续）: {exc}")
    if identity_course is not None:
        pipeline_runtime.forget(identity_course)  # 触发下次检索时按磁盘重建
    return {
        "success": True,
        "document_name": document_name,
        "course_id": identity_course,
        "mode": "ENGINE",
        "code": 200,
    }


# ---------------- 检索（真实 retrieve_documents：HyDE + BM25/FAISS + 图谱 + 重排） ----------------
@router.post("/api/v1/deepgraph/retrieve")
def retrieve(req: RetrieveRequest):
    if not engine_available():
        return _degrade(f"引擎依赖不可用（缺：{'；'.join(engine_dep_errors())}）")
    pipeline = pipeline_runtime.pipeline_for(req.course_id)
    if pipeline is None:
        return _degrade(
            f"课程 {req.course_id} 尚未构建文档检索索引，请先调用 POST /api/v1/deepgraph/ingest"
        )
    try:
        with _SESSION_LOCK:
            return query_service.retrieve_impl(req, pipeline)
    except Exception as exc:
        traceback.print_exc()
        return _degrade(f"检索失败：{type(exc).__name__}: {exc}")


# ---------------- 问答（真实 generate_llm_response，上下文按平台约定格式组装） ----------------
@router.post("/api/v1/deepgraph/qa")
def qa(req: QaRequest):
    if not engine_available():
        return _degrade(f"引擎依赖不可用（缺：{'；'.join(engine_dep_errors())}）")
    if req.answer_mode not in ANSWER_MODES:
        raise HTTPException(status_code=422, detail=f"answer_mode 须为 {sorted(ANSWER_MODES)} 之一")
    pipeline = pipeline_runtime.pipeline_for(req.course_id)
    if pipeline is None:
        return _degrade(
            f"课程 {req.course_id} 尚未构建文档检索索引，请先调用 POST /api/v1/deepgraph/ingest"
        )
    try:
        with _SESSION_LOCK:
            return query_service.qa_impl(req, pipeline)
    except Exception as exc:
        traceback.print_exc()
        return _degrade(f"问答失败：{type(exc).__name__}: {exc}")


# ---------------- 章节知识图谱（真实 build_chapter_knowledge_graph + Neo4j 同步） ----------------
@router.post("/api/v1/deepgraph/chapter-graph")
def chapter_graph(req: ChapterGraphRequest):
    if not engine_available():
        return _degrade(f"引擎依赖不可用（缺：{'；'.join(engine_dep_errors())}）")
    doc_name = _course_doc_name(req.course_id, req.document_name)
    chapter_text = req.chapter_text
    chapter_name = req.chapter_name or ""
    if not chapter_text:
        chapters = persistence.load_chapters(doc_name)
        if not chapters:
            return _degrade(
                f"文档「{req.document_name}」没有章节切分数据（入库时请 build_chapter=true，或直接提供 chapter_text）"
            )
        if not chapter_name:
            raise HTTPException(status_code=422, detail="chapter_name 不能为空（或直接提供 chapter_text）")
        if chapter_name not in chapters:
            raise HTTPException(status_code=404, detail=f"章节「{chapter_name}」不存在")
        chapter_text = chapters[chapter_name]
    safe_chapter = (chapter_name or "custom").replace("/", "_").replace("\\", "_").replace(" ", "")
    chapter_source = f"{doc_name}_chapter_{safe_chapter}"
    try:
        logs: List[dict] = []

        def progress_callback(stage, message, detail):
            logs.append({"stage": stage, "message": message, "detail": (detail or "")[:400]})

        kg = chatbot_backend.build_chapter_graph_backend(chapter_name or req.document_name, chapter_text, progress_callback)
        if kg is None or kg.number_of_edges() == 0:
            return _degrade("未能从该章提取出有效三元组（请检查 LLM 服务或文本内容）")
        import networkx as nx

        os.makedirs("graph_data", exist_ok=True)
        graph_save_path = os.path.join("graph_data", f"{doc_name}_kg_{safe_chapter}.json")
        try:
            with open(graph_save_path, "w", encoding="utf-8") as f:
                json.dump(nx.node_link_data(kg), f, ensure_ascii=False)
        except Exception as exc:
            print(f"[deepgraph] 章节图谱本地存档失败（继续）: {exc}")
        neo4j_synced = False
        try:
            neo4j_db.clear_source_data(chapter_source)
            neo4j_db.insert_triplets_from_graph(kg, chapter_source, graph_type="chapter")
            neo4j_db.insert_triplets_from_graph(kg, doc_name, graph_type="chapter")
            neo4j_synced = True
        except Exception as exc:
            print(f"[deepgraph] Neo4j 存储失败（请确保 Neo4j 已启动）: {exc}")
        # 课程知识图谱桥接：真实抽取的三元组并入 kg_service 课程图谱（平台「知识图谱」页数据源）
        kg_sync = sync_chapter_graph_to_course_kg(req.course_id, kg, doc_name)
        relations = [
            {"source": str(u), "relation": (data or {}).get("label", "相关"), "target": str(v)}
            for u, v, data in list(kg.edges(data=True))[:50]
        ]
        return {
            "success": True,
            "course_id": req.course_id,
            "document_name": doc_name,
            "chapter": chapter_name,
            "nodes": kg.number_of_nodes(),
            "edges": kg.number_of_edges(),
            "relations": relations,
            "neo4j_synced": neo4j_synced,
            "course_graph_sync": kg_sync,
            "logs": logs[:30],
            "mode": "ENGINE",
            "code": 200,
        }
    except Exception as exc:
        traceback.print_exc()
        return _degrade(f"章节图谱构建失败：{type(exc).__name__}: {exc}")


# ---------------- 学习路径（真实 query_learning_path：Neo4j 反向追溯 + 本地图回退） ----------------
@router.post("/api/v1/deepgraph/learning-path")
def learning_path(req: LearningPathRequest):
    if not engine_available():
        return _degrade(f"引擎依赖不可用（缺：{'；'.join(engine_dep_errors())}）")
    pipeline = pipeline_runtime.pipeline_for(req.course_id) if req.course_id is not None else None
    source_doc = ""
    if pipeline is not None:
        _sync_session_state(req.course_id, pipeline)
        doc_names = pipeline.get("doc_names") or []
        source_doc = doc_names[-1] if doc_names else ""
    try:
        result = neo4j_db.query_learning_path(
            target_entity=req.target.strip(),
            source_doc=source_doc or None,
            max_depth=req.max_depth,
            search_all_sources=req.search_all_sources,
        )
        return {
            "target": req.target,
            "path_text": result,
            "source_doc": source_doc,
            "mode": "ENGINE",
            "code": 200,
        }
    except Exception as exc:
        traceback.print_exc()
        return _degrade(f"学习路径生成失败：{type(exc).__name__}: {exc}")


# ---------------- 课程图谱聚合（供 Java 同步进 MySQL knowledge_points/relations） ----------------
# 平台「知识图谱」页渲染 MySQL 业务表（/knowledge/points/graph）——本端点把某文档
# 已归档的全部章节图谱（graph_data/{doc}_kg_*.json，LLM 真实抽取产物）与层次大纲树
# （{doc}_hierarchical.json）聚合成 nodes/edges，供 Java 门面幂等落库。

@router.get("/api/v1/deepgraph/course-graph")
def course_graph(course_id: int = Query(...), document_name: str = Query(...)):
    if not engine_available():
        return _degrade(f"引擎依赖不可用（缺：{'；'.join(engine_dep_errors())}）")
    doc_name = _course_doc_name(course_id, document_name)
    try:
        import networkx as nx

        edges = []
        node_meta: Dict[str, dict] = {}
        chapters: List[str] = []
        os.makedirs("graph_data", exist_ok=True)
        prefix = f"{doc_name}_kg_"
        for file_name in sorted(os.listdir("graph_data")):
            if not file_name.startswith(prefix) or not file_name.endswith(".json"):
                continue
            chapter_name = file_name[len(prefix):-len(".json")]
            chapters.append(chapter_name)
            try:
                with open(os.path.join("graph_data", file_name), "r", encoding="utf-8") as f:
                    graph = nx.node_link_graph(json.load(f))
            except Exception as exc:
                print(f"[deepgraph] 章节图谱归档读取失败（跳过 {chapter_name[:40]}）: {exc}")
                continue
            for u, v, data in graph.edges(data=True):
                relation = (data or {}).get("label") or "相关"
                evidence = _edge_evidence(data)
                for name in (str(u), str(v)):
                    meta = node_meta.setdefault(name, {"type": "CONCEPT", "evidence": ""})
                    if not meta["evidence"] and evidence:
                        meta["evidence"] = evidence[:400]
                edges.append({"source": str(u), "target": str(v),
                              "relation": str(relation)[:60],
                              "evidence": evidence[:400], "chapter": chapter_name[:120]})

        tree_path = os.path.join("graph_data", f"{doc_name}_hierarchical.json")
        if os.path.exists(tree_path):
            try:
                with open(tree_path, "r", encoding="utf-8") as f:
                    tree = json.load(f)
            except Exception as exc:
                print(f"[deepgraph] 层次树读取失败（骨架跳过）: {exc}")
                tree = None
            if tree:
                def walk(node: dict, parent_name: Optional[str]) -> None:
                    name = (node or {}).get("name")
                    if not name:
                        return
                    name = str(name)
                    node_meta.setdefault(name, {"type": "CONCEPT", "evidence": ""})["type"] = "CHAPTER"
                    if parent_name:
                        node_meta[name]["type"] = "CHAPTER"
                        edges.append({"source": name, "target": parent_name,
                                      "relation": "包含章节", "evidence": "",
                                      "chapter": (tree.get("name") or "")[:120]})
                    for child in (node or {}).get("children") or []:
                        walk(child, name)

                walk(tree, None)

        # 三元组判重（跨章重复抽取同一关系只保留一条，章节字段保留首见）
        seen = set()
        deduped_edges = []
        for e in edges:
            key = (e["source"], e["target"], e["relation"])
            if key in seen:
                continue
            seen.add(key)
            deduped_edges.append(e)

        nodes = [{"name": name, "type": meta["type"], "evidence": meta["evidence"]}
                 for name, meta in sorted(node_meta.items())]
        return {"course_id": course_id, "document_name": doc_name,
                "chapters": chapters, "nodes": nodes, "edges": deduped_edges,
                "mode": "ENGINE", "code": 200}
    except Exception as exc:
        traceback.print_exc()
        return _degrade(f"课程图谱聚合失败：{type(exc).__name__}: {exc}")


# ---------------- 知识库端点挂载（Q-03 双引擎收敛：知识库 → 本服务） ----------------
# 挂载点与原知识库服务完全同名（/api/v1/rag/*），客户端零改动。中间件只保留本服务的
# `_request_guard` 一套（X-Internal-Key 校验 + trace 透传 + 限流），不再叠加原服务的。
from ..knowledge_base.api import router as knowledge_router  # noqa: E402  - 放在末尾便于追溯收敛位置

router.include_router(knowledge_router)

# 启动自检用的一行日志（在导入期打印，避免用已弃用的 on_event("startup")）
_MERGED_RAG_PATHS = sorted({f"{sorted(r.methods)[0]} {r.path}" for r in knowledge_router.routes})
print(
    "[deepgraph] Q-03 收敛完成：本服务同时承载 deepgraph 与知识库端点，"
    f"知识库端点 {len(_MERGED_RAG_PATHS)} 个"
)

