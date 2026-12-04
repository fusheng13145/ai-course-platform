"""`scripts/check-refactor-baseline.py` 的守卫测试（重构棘轮）。

为什么测它：重构期最危险的是"结构倒退但测试全绿"——legacy 端口被新脚本重新引用、
巨型视图继续膨胀。本文件用阴性对照证明检测器真能抓住人造违规，再断言真实仓库
与基线一致；否则"通过"只是一句不可证伪的话。

运行：`python -m pytest scripts/tests/test_refactor_baseline.py -q`（仓库根）。
"""

import importlib.util
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MODULE_PATH = ROOT / "scripts" / "check-refactor-baseline.py"


def _load_module():
    assert MODULE_PATH.exists(), f"重构棘轮脚本不存在：{MODULE_PATH}"
    spec = importlib.util.spec_from_file_location("check_refactor_baseline", MODULE_PATH)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


rb = _load_module()


def _write(root: Path, rel: str, text: str) -> Path:
    path = root / rel
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")
    return path


def test_new_legacy_reference_is_caught(tmp_path):
    _write(tmp_path, "backend/src/X.java", 'String u = "http://localhost:8001";')
    baseline = {"legacy_ports": {}, "large_files": {}, "structural_counts": {}}
    current = rb.scan(tmp_path)
    result = rb.check(baseline, current)
    assert any("新增 legacy" in v and "X.java" in v for v in result["violations"])


def test_legacy_growth_is_caught(tmp_path):
    _write(tmp_path, "backend/src/X.java", "8001 8001")
    baseline = {"legacy_ports": {"backend/src/X.java": 1}, "large_files": {}, "structural_counts": {}}
    current = rb.scan(tmp_path)
    result = rb.check(baseline, current)
    assert any("增长" in v and "1→2" in v for v in result["violations"])


def test_legacy_shrink_is_allowed_and_reported(tmp_path):
    _write(tmp_path, "backend/src/X.java", "8001")
    baseline = {"legacy_ports": {"backend/src/X.java": 2}, "large_files": {}, "structural_counts": {}}
    current = rb.scan(tmp_path)
    result = rb.check(baseline, current)
    assert result["violations"] == []
    assert any("2→1" in s for s in result["shrunk"])


def test_new_large_file_is_caught(tmp_path):
    _write(tmp_path, "backend/src/Big.java", "x" * (rb.LARGE_FILE_BYTES + 1))
    baseline = {"legacy_ports": {}, "large_files": {}, "structural_counts": {}}
    current = rb.scan(tmp_path)
    result = rb.check(baseline, current)
    assert any("新增超大文件" in v and "Big.java" in v for v in result["violations"])


def test_large_file_growth_is_caught(tmp_path):
    path = _write(tmp_path, "backend/src/Big.java", "x" * (rb.LARGE_FILE_BYTES + 1))
    baseline = {
        "legacy_ports": {},
        "large_files": {"backend/src/Big.java": int(path.stat().st_size / 1.5)},
        "structural_counts": {},
    }
    current = rb.scan(tmp_path)
    result = rb.check(baseline, current)
    assert any("增长超过" in v for v in result["violations"])


def test_excluded_dirs_and_self_are_ignored(tmp_path):
    _write(tmp_path, "backend/src/node_modules/pkg/index.js", "8001")
    _write(tmp_path, "scripts/check-refactor-baseline.py", "8001")
    _write(tmp_path, "python-services/kg_service/.venv/lib/x.py", "8501")
    current = rb.scan(tmp_path)
    assert current["legacy_ports"] == {}


def test_real_repo_matches_baseline():
    baseline = rb.load_baseline(ROOT)
    current = rb.scan(ROOT)
    result = rb.check(baseline, current)
    assert result["violations"] == [], "\n".join(result["violations"])
