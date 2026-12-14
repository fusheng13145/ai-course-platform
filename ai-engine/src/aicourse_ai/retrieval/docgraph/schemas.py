"""DeepGraph 文档图谱 RAG 的请求模型。"""
from __future__ import annotations

from typing import List, Optional

from pydantic import BaseModel, Field


class IngestRequest(BaseModel):
    course_id: int = Field(ge=1)
    document_name: str = Field(min_length=1, max_length=255)
    content: str = Field(min_length=1)
    build_hierarchical: bool = False
    build_global: bool = False
    build_chapter: bool = True


class RetrieveRequest(BaseModel):
    query: str = Field(min_length=1, max_length=2000)
    course_id: Optional[int] = None
    top_k: int = Field(3, ge=1, le=10)
    document_names: Optional[List[str]] = None
    enable_hyde: Optional[bool] = None
    enable_graph_rag: Optional[bool] = None
    enable_reranking: Optional[bool] = None


class QaRequest(BaseModel):
    question: str = Field(min_length=1, max_length=2000)
    course_id: Optional[int] = None
    document_name: Optional[str] = None
    document_names: Optional[List[str]] = None
    chat_history: List[dict] = []
    answer_mode: str = Field("向量检索 + 知识图谱", max_length=32)
    enable_hyde: Optional[bool] = None
    enable_graph_rag: Optional[bool] = None
    enable_reranking: Optional[bool] = None


class ChapterGraphRequest(BaseModel):
    course_id: int = Field(ge=1)
    document_name: str = Field(min_length=1, max_length=255)
    chapter_name: Optional[str] = None
    chapter_text: Optional[str] = None


class LearningPathRequest(BaseModel):
    target: str = Field(min_length=1, max_length=120)
    course_id: Optional[int] = None
    max_depth: int = Field(3, ge=1, le=4)
    search_all_sources: bool = True
