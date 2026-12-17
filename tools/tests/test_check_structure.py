"""check-structure.py 的阴性/阳性对照。

守卫本身不做真实文件系统写入；这里用纯函数构造“人造违规”，
证明每条规则确实能抓住目标形态，而不是只会在空集合上返回绿。
测试与其它脚本守卫同套件（`python -m pytest tools/tests -q`），
保证守卫改动与测试改动在同一轮 CI/本地门禁里被一起执行。
"""

from __future__ import annotations

import importlib.util
import sys
from pathlib import Path

import pytest

SCRIPT = Path(__file__).resolve().parents[2] / "tools" / "ci" / "check-structure.py"


def load_module():
    spec = importlib.util.spec_from_file_location("check_structure", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


@pytest.fixture(scope="module")
def mod():
    return load_module()


def test_top_level_allowlist_catches_unknown_dir(mod):
    violations = mod.top_level_violations(["backend/a.java", "mystery/b.py"])
    assert [v.rule for v in violations] == ["top-level-allowlist"]
    assert violations[0].path == "mystery"


def test_artifact_dirs_and_files_caught(mod):
    files = [
        "backend/target/classes/A.class",
        "frontend/test-results/report.json",
        "logs/run.log",
        "docs/ok.md",
        "frontend/tools/p10-results.json",
    ]
    violations = mod.artifact_violations(files)
    assert {v.rule for v in violations} == {"artifact-dir", "artifact-file"}
    assert any("target" in v.path for v in violations)
    assert any("p10-results.json" in v.path for v in violations)


def test_second_level_runtime_caught(mod):
    violations = mod.second_level_violations(["docs/runtime/x.md", "docs/operations/y.md"])
    assert len(violations) == 1
    assert violations[0].path == "docs/runtime/x.md"


def test_capability_package_must_be_unique(mod):
    good = ["ai-engine/src/aicourse_ai/app.py"]
    assert mod.capability_violations(good) == []
    bad = [
        "ai-engine/src/aicourse_ai/app.py",
        "ai-engine/src/aicourse_engine/app.py",
        "python-services/app.py",
    ]
    rules = [v.rule for v in mod.capability_violations(bad)]
    assert rules.count("single-capability-package") == 2


def test_frontend_target_tree_catches_legacy_paths(mod):
    files = [
        "frontend/src/app/main.ts",
        "frontend/src/features/course/views/CourseView.vue",
        "frontend/src/ui/legacy.vue",
        "frontend/src/utils/old.ts",
        "frontend/src/main.ts",
    ]
    violations = mod.frontend_violations(files)
    assert {v.rule for v in violations} == {"frontend-target-tree"}
    assert any("ui" in v.path for v in violations)
    assert any(v.path == "frontend/src/main.ts" for v in violations)


def test_frontend_top_level_allows_only_target_dirs(mod):
    files = [
        "frontend/src/app/main.ts",
        "frontend/src/design/Shell.vue",
        "frontend/src/features/course/views/CourseView.vue",
        "frontend/src/shared/utils/x.ts",
        "frontend/src/vite-env.d.ts",
        "frontend/src/monitoring/index.ts",
    ]
    violations = mod.frontend_violations(files)
    assert {v.rule for v in violations} == {"frontend-target-tree"}
    assert any(v.path == "frontend/src/monitoring/index.ts" for v in violations)
    assert any(v.path == "frontend/src/monitoring" for v in violations)


def test_doc_rules_catch_root_and_dated_docs(mod):
    violations = mod.doc_violations(
        ["README.md", "AGENTS.md", "CHANGELOG.md", "docs/2026-12-14-plan.md"]
    )
    assert {v.rule for v in violations} == {"root-main-doc", "dated-main-doc"}


def test_resource_size_exception_is_explicit(mod, tmp_path):
    big = "backend/src/main/resources/db/seed-demo/V5__rich_seed_data.sql"
    other = "backend/src/main/resources/db/seed-demo/V6__other.sql"
    for path in (big, other):
        full = tmp_path / path
        full.parent.mkdir(parents=True, exist_ok=True)
        full.write_bytes(b"x" * (mod.MAX_RESOURCE_BYTES + 1))
    violations = mod.resource_size_violations(
        tmp_path, [big, other, "backend/src/main/resources/ok.txt"]
    )
    assert [v.path for v in violations] == [other]


VALID_BACKEND = [
    "backend/src/main/java/com/aicourse/shared/config/SecurityConfig.java",
    "backend/src/main/java/com/aicourse/knowledge/domain/LocalKnowledgeGraphProvider.java",
    "backend/src/main/java/com/aicourse/openapi/api/OpenApiV1Controller.java",
    "backend/src/main/java/com/aicourse/extension/api/ExtensionWorkbenchController.java",
]
INVALID_SHARED = "backend/src/main/java/com/aicourse/shared/api/CommonController.java"
INVALID_TOP = "backend/src/main/java/com/aicourse/integration/rag/HttpRagProvider.java"


def test_backend_package_valid_shape_has_no_violation(mod):
    assert mod.backend_package_violations(VALID_BACKEND) == []


def test_backend_package_flags_shared_api(mod):
    violations = mod.backend_package_violations(VALID_BACKEND + [INVALID_SHARED])
    assert [v.rule for v in violations] == ["backend-package"]
    assert violations[0].path == INVALID_SHARED


def test_backend_package_flags_top_level_technical_package(mod):
    violations = mod.backend_package_violations([INVALID_TOP])
    assert [v.rule for v in violations] == ["backend-package"]
    assert violations[0].path == INVALID_TOP