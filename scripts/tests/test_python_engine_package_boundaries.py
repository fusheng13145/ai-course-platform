# -*- coding: utf-8 -*-
"""Python 引擎包化边界守卫（P7 验收钉）。

为什么需要：包化完成后，历史上四个顶层目录仍作为兼容入口存在。如果没有机械守卫，
后续改动很容易把新实现写回旧目录，或让包内代码反向依赖旧模块，最终形成两套真相。
本守卫只钉“结构边界”，不替代行为测试：

1. 三个能力包 + 运行组合根必须存在；
2. 旧目录的已知入口必须是薄 wrapper（指向 `aicourse_engine`），不能重新长出实现；
3. `src/aicourse_engine` 内不得 import 旧顶层目录；
4. Hub 的 `_ROUTES` 必须全部指向包模块。
"""
from __future__ import annotations

import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PS = ROOT / "python-services"
SRC = PS / "src" / "aicourse_engine"

REQUIRED_PACKAGES = (
    SRC / "kg" / "__init__.py",
    SRC / "finetune" / "__init__.py",
    SRC / "rag" / "document_graph" / "__init__.py",
    SRC / "rag" / "knowledge_base" / "__init__.py",
    SRC / "runtime" / "hub.py",
)

LEGACY_ENTRIES = (
    PS / "kg_service" / "kg_service.py",
    PS / "kg_service" / "kg_store.py",
    PS / "kg_service" / "ipa.py",
    PS / "kg_service" / "irem.py",
    PS / "fine_tune_service" / "lora_service.py",
    PS / "fine_tune_service" / "lora_engine.py",
    PS / "fine_tune_service" / "ft_llm.py",
    PS / "engine_hub" / "hub.py",
    PS / "deepgraph_rag" / "api_server.py",
    PS / "deepgraph_rag" / "runtime_state.py",
    PS / "deepgraph_rag" / "knowledge_engine.py",
    PS / "deepgraph_rag" / "knowledge_api.py",
)

LEGACY_IMPORT_RE = re.compile(
    r"^\s*(?:from|import)\s+(kg_service|deepgraph_rag|fine_tune_service|engine_hub)(?:[.\s]|$)",
    re.MULTILINE,
)
HUB_ROUTE_RE = re.compile(r'\("(/api/v1/[^"]+)",\s*"[^"]+",\s*"([^"]+)"\)')


def test_required_package_entrypoints_exist() -> None:
    missing = [str(p.relative_to(ROOT)) for p in REQUIRED_PACKAGES if not p.is_file()]
    assert not missing, f"包化入口缺失：{missing}"


def test_legacy_entries_are_thin_wrappers() -> None:
    offenders = []
    for path in LEGACY_ENTRIES:
        assert path.is_file(), f"兼容入口不存在：{path}"
        text = path.read_text(encoding="utf-8")
        # 薄 wrapper 的判据是“指向包”，并用体积兜底防止重新长回实现。
        if "aicourse_engine" not in text or path.stat().st_size > 4096:
            offenders.append(f"{path.relative_to(ROOT)} ({path.stat().st_size}B)")
    assert not offenders, "旧目录入口不再是薄 wrapper，可能重新长出实现：" + "；".join(offenders)


def test_package_does_not_import_legacy_top_level() -> None:
    offenders = []
    scanned = 0
    for path in SRC.rglob("*.py"):
        scanned += 1
        text = path.read_text(encoding="utf-8")
        match = LEGACY_IMPORT_RE.search(text)
        if match:
            offenders.append(f"{path.relative_to(ROOT)} -> {match.group(1)}")
    # 阳性对照：确实扫到了包内模块，否则“零命中”可能是空集假绿。
    assert scanned >= 20, f"包内只扫到 {scanned} 个 .py，扫描面可能失效"
    assert not offenders, "包内出现对旧顶层目录的反向依赖：" + "；".join(offenders)


def test_hub_routes_are_package_imports() -> None:
    text = (SRC / "runtime" / "hub.py").read_text(encoding="utf-8")
    routes = HUB_ROUTE_RE.findall(text)
    assert len(routes) >= 4, f"hub 路由解析失败，只找到 {len(routes)} 条"
    bad = [(prefix, module) for prefix, module in routes if not module.startswith("aicourse_engine.")]
    assert not bad, f"hub 仍指向非包模块：{bad}"


def test_detector_catches_legacy_import() -> None:
    """阴性对照：人造一条旧目录 import，正则必须能抓住。"""
    assert LEGACY_IMPORT_RE.search("from deepgraph_rag import api_server")
    assert LEGACY_IMPORT_RE.search("import kg_service.store")
    assert not LEGACY_IMPORT_RE.search("from aicourse_engine.rag import knowledge_base")
