"""向量模型生命周期与批量编码。

模型缓存由 ``retrieval.kernel.embedding`` 统一持有；本模块只负责把语料策略的
模型名与批量参数接上去，避免每个调用点各自加载一份模型。
"""
from __future__ import annotations

from ..kernel import embedding as _kernel_embedding
from . import settings


def get_model():
    """按当前配置返回 sentence-transformers 模型（内核缓存，重复调用不重复加载）。"""
    spec = _kernel_embedding.EmbeddingSpec.sentence_transformer(settings.embed_model_name())
    return _kernel_embedding.get_embedder(spec)._load()


def as_unit_vectors(vectors):
    return _kernel_embedding.as_unit_vectors(vectors)


def embed_texts(texts: list[str]):
    model = get_model()
    vectors = model.encode(
        texts,
        normalize_embeddings=True,
        show_progress_bar=False,
        batch_size=16,
    )
    return as_unit_vectors(vectors)


def reset() -> None:
    """清空内核持有的嵌入模型缓存（契约测试隔离用）。"""
    _kernel_embedding.reset_embedders()
