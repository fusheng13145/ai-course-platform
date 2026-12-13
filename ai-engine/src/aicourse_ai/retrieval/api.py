"""retrieval 能力的统一路由面。

两个 HTTP 前缀是同一能力的两个策略，而不是两个能力：

* ``/api/v1/rag``       —— 语料策略（BM25 + 向量 + RRF + HyDE + 重排）
* ``/api/v1/deepgraph`` —— 图增强策略（文档图构建、章节图、学习路径、来源问答）

前缀是 Java 契约的兼容面。路由本身写全路径，组合根按前缀原样分发、不剥前缀。
"""

from __future__ import annotations

from fastapi import APIRouter

from .corpus.api import router as corpus_router
from .docgraph.api import router as docgraph_router

router = APIRouter()
router.include_router(docgraph_router)
router.include_router(corpus_router)
