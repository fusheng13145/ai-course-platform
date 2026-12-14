"""结构守卫的后端包规则测试：合法 shared 子目录放行，shared/api 与顶层技术包必须判红。"""

from __future__ import annotations

import importlib.util
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location(
    "check_structure", ROOT / "tools" / "ci" / "check-structure.py"
)
assert SPEC and SPEC.loader
check_structure = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = check_structure
SPEC.loader.exec_module(check_structure)

VALID = [
    "backend/src/main/java/com/aicourse/shared/config/SecurityConfig.java",
    "backend/src/main/java/com/aicourse/knowledge/domain/LocalKnowledgeGraphProvider.java",
]
INVALID_SHARED = "backend/src/main/java/com/aicourse/shared/api/CommonController.java"
INVALID_TOP = "backend/src/main/java/com/aicourse/integration/rag/HttpRagProvider.java"


def test_backend_package_valid_shape_has_no_violation() -> None:
    assert check_structure.backend_package_violations(VALID) == []


def test_backend_package_flags_shared_api() -> None:
    violations = check_structure.backend_package_violations(VALID + [INVALID_SHARED])
    assert [v.rule for v in violations] == ["backend-package"]
    assert violations[0].path == INVALID_SHARED


def test_backend_package_flags_top_level_technical_package() -> None:
    violations = check_structure.backend_package_violations([INVALID_TOP])
    assert [v.rule for v in violations] == ["backend-package"]
    assert violations[0].path == INVALID_TOP
