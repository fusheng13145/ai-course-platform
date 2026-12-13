"""知识图谱契约的请求模型。

字段约束与原 ``kg_service.py`` 保持一致；这些模型直接决定 FastAPI 的 422 行为，
迁移时不得放宽或收紧。
"""
from __future__ import annotations

from typing import List, Optional

from pydantic import BaseModel, Field


class NodeIn(BaseModel):
    course_id: int = Field(ge=1)
    name: str = Field(min_length=1, max_length=255)
    content: str = ""
    type: str = "CONCEPT"
    # 可选显式 ID：用于与 Java 侧 MySQL 知识点 ID 对齐的图同步；缺省时服务端自增
    id: Optional[int] = Field(default=None, ge=1)


class RelationIn(BaseModel):
    source_id: int = Field(ge=1)
    target_id: int = Field(ge=1)
    relation_type: str = Field(min_length=1, max_length=255)


class PathPlanIn(BaseModel):
    source_id: int = Field(ge=1)
    target_id: int = Field(ge=1)
    # 上限 12：与前端「最大跳数」输入上限(8)对齐并留余量——课程图谱的学习链
    # 普遍可达 9~10 跳（如「计算机网络的定义与组成」→「TCP拥塞控制」），
    # 旧上限 5 会让超过 5 跳的点对一律查空，Java 端被迫降级为本地 BFS（mode=LOCAL）。
    max_hops: int = Field(2, ge=1, le=12)


class IngestNodeIn(BaseModel):
    """快照节点：id 与 Java 侧 MySQL 知识点主键一致，入库按 id MERGE。"""
    id: int = Field(ge=1)
    course_id: Optional[int] = Field(default=None, ge=1)
    name: str = Field(min_length=1, max_length=255)
    content: str = ""
    type: str = "CONCEPT"


class IngestRelationIn(BaseModel):
    """快照关系：id 与 Java 侧 MySQL 知识点关系主键一致。"""
    id: int = Field(ge=1)
    source_id: int = Field(ge=1)
    target_id: int = Field(ge=1)
    relation_type: str = Field(min_length=1, max_length=255)


class IngestIn(BaseModel):
    course_id: int = Field(ge=1)
    # 兼容旧调用：不带 nodes/relations 时退化为只回读已同步数量，不写入
    nodes: List[IngestNodeIn] = Field(default_factory=list)
    relations: List[IngestRelationIn] = Field(default_factory=list)


class SubGraphIn(BaseModel):
    course_id: int = Field(ge=1)
    # 与 PathPlanIn 同口径放宽至 12（见其注释）
    max_hops: int = Field(2, ge=1, le=12)
