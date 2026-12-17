#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""SC-06 批量运维 CLI 薄入口；实现位于 tools/ops/batch_ops/。"""
from __future__ import annotations

import sys
from pathlib import Path

_SCRIPT_DIR = Path(__file__).resolve().parent
if str(_SCRIPT_DIR) not in sys.path:
    sys.path.insert(0, str(_SCRIPT_DIR))

from batch_ops import (  # noqa: E402
    ApiClient, ApiError, BatchError, apply_plan, build_plan, collect_remote_state,
    flatten_chapter_tree, load_manifest, manifest_digest, merge_manifest_issues,
    normalize_manifest, ordered_chapters, rollback_ledger, verify_manifest,
)
from batch_ops.cli import main  # noqa: E402

__all__ = [
    "ApiClient", "ApiError", "BatchError", "apply_plan", "build_plan",
    "collect_remote_state", "flatten_chapter_tree", "load_manifest", "manifest_digest",
    "merge_manifest_issues", "normalize_manifest", "ordered_chapters", "rollback_ledger",
    "verify_manifest", "main",
]

if __name__ == "__main__":
    raise SystemExit(main())
