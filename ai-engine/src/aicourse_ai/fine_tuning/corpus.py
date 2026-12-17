"""课程讲义语料的解析与清单。

只认三种来源（目录 JSON/MD/TXT、仓库内 `tools/db/data/rag_corpus.json`、none），
统一返回纯文本；数据集派生只在这里取语料，不重复实现回落链。
"""
from __future__ import annotations

import json
import os
from pathlib import Path
from typing import Optional

from .errors import StoreCorruptedError

REPO_ROOT = Path(__file__).resolve().parents[4]


def corpus_dir_or_none() -> Optional[Path]:
    """`FT_CORPUS_DIR` 存在才返回，否则 None（回落链第二级）。"""
    d = os.getenv("FT_CORPUS_DIR")
    return Path(d) if d else None


def repo_corpus_path() -> Path:
    """仓库内已版本化语料：`<repo>/tools/db/data/rag_corpus.json`（回落链第三级）。"""
    default = REPO_ROOT / "tools" / "db" / "data" / "rag_corpus.json"
    return Path(os.getenv("FT_CORPUS_JSON") or default)


def docs_to_text(docs: list) -> tuple[str, list[dict]]:
    """`[{document_name, content}, ...]` → (拼接文本, 目录行)。目录行供 GET /corpus 用。"""
    parts, toc = [], []
    for d in docs:
        if not isinstance(d, dict):
            continue
        content = (d.get("content") or "").strip()
        if not content:
            continue
        name = d.get("document_name") or d.get("name") or "未命名讲义"
        parts.append(f"# {name}\n{content}")
        toc.append({"course_id": d.get("course_id"), "document_name": name,
                    "chars": len(content)})
    return "\n\n".join(parts), toc


def corpus_source(course_id: int) -> tuple[str, str]:
    """解析课程讲义语料，**统一返回纯文本**（派生逻辑只处理一种形状）。

    优先级：`FT_CORPUS_DIR/<course_id>.{json,md,txt}` → `tools/db/data/rag_corpus.json`
    → `("none", "")`。三处皆无时调用方须给出应设置哪个变量的可操作文案。
    """
    cdir = corpus_dir_or_none()
    if cdir is not None:
        for suffix in (".json", ".md", ".txt"):
            cand = cdir / f"{course_id}{suffix}"
            if not cand.exists():
                continue
            raw = cand.read_text(encoding="utf-8")
            if suffix == ".json":
                try:
                    payload = json.loads(raw)
                except json.JSONDecodeError:
                    return "none", ""
                docs = payload.get("documents", payload) if isinstance(payload, dict) else payload
                text, _ = docs_to_text(docs if isinstance(docs, list) else [])
                return ("dir-json", text) if text else ("none", "")
            return "dir-text", raw
    path = repo_corpus_path()
    if not path.exists():
        return "none", ""
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (json.JSONDecodeError, ValueError):
        return "none", ""
    docs = payload.get("documents", payload) if isinstance(payload, dict) else payload
    if not isinstance(docs, list):
        return "none", ""
    text, _ = docs_to_text([d for d in docs
                            if isinstance(d, dict) and d.get("course_id") == course_id])
    return ("repo-json", text) if text else ("none", "")


def corpus_catalog() -> list[dict]:
    """仓库语料的课程/文档清单（`GET /corpus` 数据源，不含正文）。"""
    path = repo_corpus_path()
    if not path.exists():
        return []
    try:
        payload = json.loads(path.read_text(encoding="utf-8"))
    except (json.JSONDecodeError, ValueError):
        raise StoreCorruptedError(f"语料文件损坏：{path}")
    docs = payload.get("documents", payload) if isinstance(payload, dict) else payload
    _text, toc = docs_to_text(docs if isinstance(docs, list) else [])
    return toc
