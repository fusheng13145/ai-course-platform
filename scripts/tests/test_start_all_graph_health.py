"""启动器不能把 hub 的 KG 模块加载成功误报成图谱功能可用。"""

import importlib.util
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MODULE_PATH = ROOT / "scripts" / "start-all.py"


def _load_module():
    spec = importlib.util.spec_from_file_location("start_all_graph_health", MODULE_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


sa = _load_module()


def test_engine_flags_do_not_mistake_loaded_kg_module_for_a_working_graph(monkeypatch):
    """hub 报 kg ready，但图谱功能探针 503 时，后端不能拿到 KG_ENABLED=true。"""
    monkeypatch.setattr(sa.eng, "http_json", lambda url, timeout=2.0: {
        "code": 200, "mode": "ENGINE_HUB", "status": "ok",
        "services": [
            {"capability": "kg", "ready": True, "skipped": False, "error": None},
            {"capability": "deepgraph", "ready": True, "skipped": False, "error": None},
            {"capability": "rag", "ready": True, "skipped": False, "error": None},
            {"capability": "ft", "ready": False, "skipped": True, "error": None},
        ],
    })
    # http_json 对非 200 / Neo4j 认证失败统一返回 None。
    monkeypatch.setattr(sa.eng, "probe", lambda service: None)
    flags = sa.engine_flags(lambda port: port == 8600)
    assert flags == {"kg": False, "deepgraph": True, "rag": True, "hub": True}
