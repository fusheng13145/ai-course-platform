"""基座模型的本地缓存探测与加载目标选择。

只做“本地是否已缓存”的判定，不触发联网；未缓存时由调用方决定是否允许下载。
"""
from __future__ import annotations

import os
from pathlib import Path
from typing import Optional


def base_model_snapshot(hf_id: str) -> Optional[Path]:
    """已缓存基座的**本地 snapshot 目录**，未缓存返回 None（不触发联网）。

    为什么按目录加载而不是按仓库 ID 加载：按 ID 走 `from_pretrained` 时，transformers
    即使带 `local_files_only=True` 仍会向 Hub 发一次 revision 解析请求；离线机器上那一次
    就是 21 秒 ConnectTimeout。按目录加载则完全绕开 Hub 分支（本机实测网络请求数 = 0），
    也就不需要把进程钉成离线模式。
    """
    if not hf_id:
        return None
    try:
        from huggingface_hub import try_to_load_from_cache
        hit = try_to_load_from_cache(hf_id, "config.json")
        if isinstance(hit, str) and os.path.exists(hit):
            return Path(hit).resolve().parent
    except Exception:
        pass
    norm = hf_id.replace("/", "--")
    for base in (
        os.getenv("HF_HUB_CACHE") or "",
        os.path.join(os.getenv("HF_HOME", os.path.expanduser("~/.cache/huggingface")), "hub"),
    ):
        cache = Path(base) / f"models--{norm}" / "snapshots"
        if not cache.exists():
            continue
        for snap in sorted(cache.iterdir(), reverse=True):
            if (snap / "config.json").exists():
                return snap.resolve()
    return None


def base_model_cached(hf_id: str) -> bool:
    """基座模型是否已本地缓存（**不触发联网**，语义同 `retrieval/corpus/settings.py` 的 `embed_model_cached`）。"""
    return base_model_snapshot(hf_id) is not None


def load_target(hf_id: str) -> str:
    """`from_pretrained` 该拿什么：已缓存给本地目录，未缓存给仓库 ID（此时才可能下载）。"""
    snap = base_model_snapshot(hf_id)
    return str(snap) if snap else hf_id
