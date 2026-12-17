"""启动器的引擎在册探测与完整启动就绪判定。"""

import importlib.util
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MODULE_PATH = ROOT / "tools" / "ops" / "start-all.py"


def _load_module():
    spec = importlib.util.spec_from_file_location("start_all_graph_health", MODULE_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


sa = _load_module()


def test_launcher_runs_directly_from_repository_root():
    """双击入口从仓库根执行时，也能加载拆出的 startup_readiness 模块。"""
    result = subprocess.run(
        [sys.executable, str(MODULE_PATH), "status"],
        cwd=ROOT,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=30,
        check=False,
    )
    assert result.returncode == 0, result.stderr
    assert "mode=status" in result.stdout
    assert "ModuleNotFoundError" not in result.stderr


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


def test_engine_flags_hub_unhealthy_is_honest(monkeypatch):
    """阴性对照：hub 端口在听但 /health 不通时，能力探针不能报假绿。"""
    monkeypatch.setattr(sa.eng, "http_json", lambda url, timeout=2.0: None)
    flags = sa.engine_flags(lambda port: port == 8600)
    assert flags == {"kg": False, "deepgraph": False, "rag": False, "hub": True}


def test_startup_ready_requires_every_enabled_service_and_live_graph():
    want = {
        "ollama": False,
        "minio": True,
        "neo4j": True,
        "hub": True,
        "api": True,
        "web": True,
    }
    status = {
        "ollama": False,
        "minio": True,
        "neo4j": True,
        "hub": True,
        "api": True,
        "web": True,
    }
    assert sa.startup_ready(status, want, kg_healthy=True) is True
    # Ollama 不需要时允许不在线，但 API 或图谱功能任一失败都不能算完整启动。
    assert sa.startup_ready({**status, "api": False}, want, kg_healthy=True) is False
    assert sa.startup_ready(status, want, kg_healthy=False) is False
    assert sa.startup_failures({**status, "api": False}, want, kg_healthy=False) == ["api", "kg"]
