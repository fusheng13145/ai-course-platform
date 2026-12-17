# -*- coding: utf-8 -*-
"""SC-06 批量运维工具包。"""
from .client import ApiClient
from .common import ApiError, BatchError
from .cli import merge_manifest_issues
from .execute import apply_plan, rollback_ledger
from .manifest import load_manifest, manifest_digest, normalize_manifest
from .planning import build_plan, collect_remote_state, flatten_chapter_tree, ordered_chapters
from .verify import verify_manifest

__all__ = [
    "ApiClient", "ApiError", "BatchError",
    "apply_plan", "rollback_ledger",
    "load_manifest", "manifest_digest", "normalize_manifest",
    "build_plan", "collect_remote_state", "flatten_chapter_tree", "ordered_chapters",
    "verify_manifest",
]
