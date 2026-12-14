# -*- coding: utf-8 -*-
"""AI 引擎包边界守卫（ai-engine 新布局）。

为什么需要：`ai-engine` 是新的唯一实现根，旧 `python-services` 只保留为回滚基线。
如果没有机械守卫，后续改动很容易把实现写回旧目录，或让新包反向依赖旧包，
最终形成两套真相。

本守卫只钉“结构边界”，不替代行为测试：

1. 三类能力切片（knowledge_graph / retrieval / fine_tuning）与组合根必须存在；
2. 旧包的已知入口必须不存在（不是薄 wrapper）；
3. `src/aicourse_ai` 内不得 import 旧 `aicourse_engine` 或旧顶层目录；
4. 组合根 `app.py` 的 `_ROUTES` 必须全部指向新包。
"""
from __future__ import annotations

import ast
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ENGINE = ROOT / "ai-engine"
SRC = ENGINE / "src" / "aicourse_ai"
OLD = ROOT / "python-services" / "src" / "aicourse_engine"

REQUIRED_PACKAGES = (
    SRC / "app.py",
    SRC / "knowledge_graph" / "__init__.py",
    SRC / "retrieval" / "__init__.py",
    SRC / "retrieval" / "app.py",
    SRC / "retrieval" / "corpus" / "__init__.py",
    SRC / "retrieval" / "docgraph" / "__init__.py",
    SRC / "fine_tuning" / "__init__.py",
    SRC / "core" / "paths.py",
)

# §5.4-2：一层对所有子项都成立就删。ai-engine 顶层只允许组合根、共享内核与三个能力域。
TOP_LEVEL_ALLOWED = {
    "app.py",
    "main.py",
    "core",
    "knowledge_graph",
    "retrieval",
    "fine_tuning",
}

REMOVED_ENTRIES = (
    ROOT / "python-services" / "kg_service" / "kg_service.py",
    ROOT / "python-services" / "kg_service" / "kg_store.py",
    ROOT / "python-services" / "kg_service" / "ipa.py",
    ROOT / "python-services" / "kg_service" / "irem.py",
    ROOT / "python-services" / "fine_tune_service" / "lora_service.py",
    ROOT / "python-services" / "fine_tune_service" / "lora_engine.py",
    ROOT / "python-services" / "fine_tune_service" / "ft_llm.py",
    ROOT / "python-services" / "engine_hub" / "hub.py",
    ROOT / "python-services" / "deepgraph_rag" / "api_server.py",
    ROOT / "python-services" / "deepgraph_rag" / "runtime_state.py",
    ROOT / "python-services" / "deepgraph_rag" / "knowledge_engine.py",
    ROOT / "python-services" / "deepgraph_rag" / "knowledge_api.py",
)

LEGACY_IMPORT_RE = re.compile(
    r"^\s*(?:from|import)\s+(aicourse_engine|kg_service|deepgraph_rag|fine_tune_service|engine_hub)(?:[.\s]|$)",
    re.MULTILINE,
)
HUB_ROUTE_RE = re.compile(r'\("(/api/v1/[^"]+|/weights)",\s*"[^"]+",\s*"([^"]+)"\)')


def test_required_package_entrypoints_exist() -> None:
    missing = [str(p.relative_to(ROOT)) for p in REQUIRED_PACKAGES if not p.is_file()]
    assert not missing, f"新引擎入口缺失：{missing}"


def test_legacy_entries_are_gone() -> None:
    leftovers = [str(p.relative_to(ROOT)) for p in REMOVED_ENTRIES if p.exists()]
    assert not leftovers, "旧目录入口仍在（旧包未收口）：" + "；".join(leftovers)


def test_new_package_does_not_import_legacy_package() -> None:
    offenders = []
    scanned = 0
    for path in SRC.rglob("*.py"):
        scanned += 1
        text = path.read_text(encoding="utf-8")
        match = LEGACY_IMPORT_RE.search(text)
        if match:
            offenders.append(f"{path.relative_to(ROOT)} -> {match.group(1)}")
    # 阳性对照：确实扫到了新包模块，否则“零命中”可能是空集假绿。
    assert scanned >= 20, f"新包只扫到 {scanned} 个 .py，扫描面可能失效"
    assert not offenders, "新包出现对旧实现的反向依赖：" + "；".join(offenders)


def test_composition_root_routes_point_at_new_package() -> None:
    text = (SRC / "app.py").read_text(encoding="utf-8")
    routes = HUB_ROUTE_RE.findall(text)
    assert len(routes) >= 4, f"组合根路由解析失败，只找到 {len(routes)} 条"
    bad = [(prefix, module) for prefix, module in routes if not module.startswith("aicourse_ai.")]
    assert not bad, f"组合根仍指向旧模块：{bad}"


def test_corpus_service_is_a_thin_facade() -> None:
    """`retrieval/corpus/service.py` 只允许门面重导出 + `reset_store` 编排，不得重新长实现。"""
    service = SRC / "retrieval" / "corpus" / "service.py"
    text = service.read_text(encoding="utf-8")
    tree = ast.parse(text)
    defs = [node.name for node in tree.body if isinstance(node, (ast.FunctionDef, ast.AsyncFunctionDef))]
    assert defs == ["reset_store"], f"corpus/service.py 又出现实现函数：{defs}"
    assert not any(isinstance(node, ast.ClassDef) for node in tree.body), "corpus/service.py 又出现类定义"
    assert "__all__" in text, "语料门面缺少导出清单"

    offenders = []
    scanned = 0
    for path in (SRC / "retrieval" / "corpus").glob("*.py"):
        if path.name in {"api.py", "service.py"}:
            continue
        scanned += 1
        body = path.read_text(encoding="utf-8")
        if re.search(r"(?:from\s+|import\s+)\.?\s*import\s+service", body):
            offenders.append(path.name)
    # 阳性对照：语料包除 api/service 外确实还有实现模块，避免空集假绿。
    assert scanned >= 8, f"corpus 实现模块只扫到 {scanned} 个"
    assert not offenders, f"语料实现模块反向依赖门面：{offenders}"


def test_fine_tuning_service_is_a_thin_facade() -> None:
    """`service.py` 只能重导出，不能重新长出实现；实现模块也不得反向依赖门面。"""
    service = SRC / "fine_tuning" / "service.py"
    text = service.read_text(encoding="utf-8")
    assert "def " not in text and "class " not in text, "fine_tuning/service.py 又出现实现定义"
    assert "__all__" in text, "门面缺少导出清单，外部看不到能力边界"

    offenders = []
    scanned = 0
    for path in (SRC / "fine_tuning").glob("*.py"):
        if path.name in {"api.py", "app.py", "service.py"}:
            continue
        scanned += 1
        body = path.read_text(encoding="utf-8")
        if re.search(r"(?:from\s+|import\s+)\.?\s*import\s+service", body):
            offenders.append(path.name)
    # 阳性对照：除 api/app/service 外确实还有实现模块，避免空集假绿。
    assert scanned >= 8, f"fine_tuning 实现模块只扫到 {scanned} 个"
    assert not offenders, f"实现模块反向依赖门面：{offenders}"


def test_document_graph_routes_do_not_own_process_state() -> None:
    """路由层不得重新长回管道缓存/重排器；这些状态必须留在应用模块（阳性对照见下）。"""
    api = SRC / "retrieval" / "docgraph" / "api.py"
    text = api.read_text(encoding="utf-8")
    for forbidden in ("_PIPELINES", "_PIPELINE_LOCK", "_RERANKER", "_rebuild_pipeline_from_disk"):
        assert forbidden not in text, f"docgraph/api.py 又持有进程状态：{forbidden}"
    for required in ("ingest_service", "query_service", "pipeline_cache", "state_sync"):
        assert required in text, f"docgraph/api.py 未接入应用模块：{required}"
    # 阳性对照：应用模块确实存在，避免“文件改名后守卫恒真”。
    for name in ("ingest_service.py", "query_service.py", "pipeline_cache.py", "state_sync.py"):
        assert (api.parent / name).is_file(), f"缺少应用模块：{name}"


def test_no_umbrella_layer_and_no_unknown_top_level_entries() -> None:
    """§5.4-2：`capabilities` 对所有子项都成立，不提供区分信息，不得复活。"""
    entries = {
        p.name
        for p in SRC.iterdir()
        if not p.name.startswith("__") and (p.is_dir() or p.suffix == ".py")
    }
    assert "capabilities" not in entries, "ai-engine 又长出 capabilities 伞层"
    extra = entries - TOP_LEVEL_ALLOWED
    assert not extra, f"ai-engine 顶层出现未登记目录：{sorted(extra)}"


def test_detector_catches_legacy_import() -> None:
    """阴性对照：人造一条旧目录 import，正则必须能抓住。"""
    assert LEGACY_IMPORT_RE.search("from aicourse_engine.kg import ipa")
    assert LEGACY_IMPORT_RE.search("from deepgraph_rag import api_server")
    assert not LEGACY_IMPORT_RE.search("from aicourse_ai.retrieval import corpus")
