"""嵌入提供方：模型缓存、离线探测与统一编码入口。

策略差异只保留在 ``EmbeddingSpec``：语料策略用 SentenceTransformer（单位向量，
内积检索），文档图谱策略用 Ollama（原始向量，L2 检索）。模型加载、缓存探测与
状态上报由本模块唯一实现，策略不得各自持有 ``_model_holder``。
"""
from __future__ import annotations

import logging
import os
import threading
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Optional

logger = logging.getLogger(__name__)

os.environ.setdefault("HF_ENDPOINT", "https://hf-mirror.com")

_DEP_ERRORS: list[str] = []
_dep_lock = threading.Lock()


def record_dep_error(name: str, exc: Exception) -> None:
    with _dep_lock:
        _DEP_ERRORS.append(f"{name}: {exc}")


def dep_errors() -> list[str]:
    with _dep_lock:
        return list(_DEP_ERRORS)


try:
    import numpy as _np
except Exception as exc:  # pragma: no cover - 环境相关
    _np = None
    record_dep_error("numpy", exc)

# Windows 实测坑（2026-11-15）：torch(cu126) 就绪后，首次加载 pyarrow.dataset 的
# C 扩展会触发 access violation（0xC0000005）。在 sentence_transformers 之前预加载。
try:
    import pyarrow.dataset as _pa_dataset  # noqa: F401
except Exception as exc:  # pragma: no cover
    _pa_dataset = None
    record_dep_error("pyarrow.dataset", exc)

try:
    from sentence_transformers import SentenceTransformer as _SentenceTransformer
except Exception as exc:  # pragma: no cover
    _SentenceTransformer = None
    record_dep_error("sentence-transformers", exc)

try:
    from langchain_ollama import OllamaEmbeddings as _OllamaEmbeddings
except Exception as exc:  # pragma: no cover
    _OllamaEmbeddings = None
    record_dep_error("langchain-ollama", exc)

try:
    from langchain_core.embeddings import Embeddings as _LangchainEmbeddings
except Exception:  # pragma: no cover - 仅影响 LangChain 适配告警
    _LangchainEmbeddings = object


@dataclass(frozen=True)
class EmbeddingSpec:
    """嵌入参数。``normalize`` 决定向量是否按 L2 归一化（内积检索必须为 True）。"""

    kind: str
    model: str
    base_url: str = ""
    normalize: bool = True

    @classmethod
    def sentence_transformer(cls, model: str, normalize: bool = True) -> "EmbeddingSpec":
        return cls(kind="sentence-transformers", model=model, normalize=normalize)

    @classmethod
    def ollama(cls, model: str, base_url: str, normalize: bool = False) -> "EmbeddingSpec":
        return cls(kind="ollama", model=model, base_url=base_url, normalize=normalize)


def _hf_cache_bases() -> list[str]:
    bases = []
    if os.getenv("HF_HUB_CACHE"):
        bases.append(os.path.join(os.getenv("HF_HUB_CACHE", ""), "hub"))
    bases.append(os.path.join(os.getenv("HF_HOME", os.path.expanduser("~/.cache/huggingface")), "hub"))
    return bases


def hf_cached(model_name: str, probe_file: str = "config.json") -> bool:
    """通用 HF 缓存探测（**不联网**）。"""
    try:
        from huggingface_hub import try_to_load_from_cache
        return isinstance(try_to_load_from_cache(model_name, probe_file), str)
    except Exception:
        pass
    norm = model_name.replace("/", "--")
    for base in _hf_cache_bases():
        snap = Path(base) / f"models--{norm}" / "snapshots"
        if snap.exists() and any(p.name == probe_file for p in snap.rglob("*") if p.is_file()):
            return True
    return False


def embed_model_cached(model_name: str) -> bool:
    """SentenceTransformer 形态模型的缓存探测（**不联网**）。"""
    return hf_cached(model_name, "config_sentence_transformers.json")


def as_unit_vectors(vecs: Any) -> Any:
    """按行 L2 归一化；零向量保持全 0，维度非法抛 ValueError。"""
    if _np is None:
        raise RuntimeError("numpy 不可用，无法归一化向量")
    arr = _np.asarray(vecs, dtype="float32")
    if arr.ndim == 1:
        arr = arr.reshape(1, -1)
    if arr.ndim != 2:
        raise ValueError(f"向量维度非法：期望 1D/2D，实际 ndim={arr.ndim}")
    norms = _np.linalg.norm(arr, axis=1, keepdims=True)
    norms = _np.where(norms == 0, 1.0, norms)
    return arr / norms


class SentenceTransformerEmbedder:
    """SentenceTransformer 模型：首次用时加载，未缓存时允许在线下载。"""

    def __init__(self, spec: EmbeddingSpec):
        self.spec = spec
        self._model = None
        self._lock = threading.Lock()

    def _load(self):
        if self._model is not None:
            return self._model
        with self._lock:
            if self._model is not None:
                return self._model
            if _SentenceTransformer is None:
                raise RuntimeError("sentence-transformers 不可用：" + "; ".join(dep_errors()))
            kwargs: dict[str, Any] = {}
            if embed_model_cached(self.spec.model):
                kwargs["local_files_only"] = True
            self._model = _SentenceTransformer(self.spec.model, **kwargs)
        return self._model

    def embed(self, texts: list[str]):
        model = self._load()
        vecs = model.encode(
            [str(t or "") for t in texts],
            normalize_embeddings=bool(self.spec.normalize),
            show_progress_bar=False,
            batch_size=16,
        )
        return as_unit_vectors(vecs) if self.spec.normalize else _np.asarray(vecs, dtype="float32")

    def embed_documents(self, texts: list[str]) -> list[list[float]]:
        return self.embed(texts).tolist()

    def embed_query(self, text: str) -> list[float]:
        return self.embed([text])[0].tolist()

    def status(self) -> dict:
        return {
            "kind": self.spec.kind,
            "model": self.spec.model,
            "cached": embed_model_cached(self.spec.model),
            "loaded": self._model is not None,
        }


class OllamaEmbedder(_LangchainEmbeddings):
    """Ollama 嵌入：包一层 LangChain 客户端，保持既有传输与向量口径。"""

    def __init__(self, spec: EmbeddingSpec):
        self.spec = spec
        self._model = None
        self._lock = threading.Lock()

    def _load(self):
        if self._model is not None:
            return self._model
        with self._lock:
            if self._model is not None:
                return self._model
            if _OllamaEmbeddings is None:
                raise RuntimeError("langchain-ollama 不可用：" + "; ".join(dep_errors()))
            self._model = _OllamaEmbeddings(
                model=self.spec.model,
                base_url=self.spec.base_url,
            )
        return self._model

    def embed_documents(self, texts: list[str]) -> list[list[float]]:
        model = self._load()
        values = [str(t or "") for t in texts]
        # 大批量文本一次性发给 Ollama 可能压垮本地 llama-server；按小批提交保持稳定。
        batch_size = 16
        out: list[list[float]] = []
        for i in range(0, len(values), batch_size):
            out.extend(model.embed_documents(values[i:i + batch_size]))
        return out

    def embed_query(self, text: str) -> list[float]:
        return self._load().embed_query(str(text or ""))

    def embed(self, texts: list[str]):
        arr = _np.asarray(self.embed_documents(texts), dtype="float32")
        return as_unit_vectors(arr) if self.spec.normalize else arr

    def status(self) -> dict:
        return {
            "kind": self.spec.kind,
            "model": self.spec.model,
            "base_url": self.spec.base_url,
            "loaded": self._model is not None,
        }


_EMBEDDERS: dict[EmbeddingSpec, Any] = {}
_EMBEDDERS_LOCK = threading.Lock()


def get_embedder(spec: EmbeddingSpec):
    """按参数复用同一嵌入实例，避免每个课程/文档重复加载模型。"""
    with _EMBEDDERS_LOCK:
        embedder = _EMBEDDERS.get(spec)
        if embedder is None:
            if spec.kind == "sentence-transformers":
                embedder = SentenceTransformerEmbedder(spec)
            elif spec.kind == "ollama":
                embedder = OllamaEmbedder(spec)
            else:
                raise ValueError(f"未知嵌入提供方：{spec.kind}")
            _EMBEDDERS[spec] = embedder
        return embedder


def reset_embedders() -> None:
    with _EMBEDDERS_LOCK:
        _EMBEDDERS.clear()
