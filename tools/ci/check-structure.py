#!/usr/bin/env python3
"""全仓结构守卫：把 docs/开发规范.md §5.5 与 §5.8 的目录规则变成可执行检查。

设计原则：
- 只读：不修改工作树，不依赖 IDE，不依赖 CI 平台；
- 单一入口：所有目录规则集中在本文件，避免“每条规则一个脚本”后再次分叉；
- 迁移期显式例外：例外必须写理由与退出条件，新增例外要改本文件并评审；
- 不钉活文件路径：只钉目录语义与产物形态，文件重命名不应触发误报。

用法：
    python tools/ci/check-structure.py
    python tools/ci/check-structure.py --verbose
"""

from __future__ import annotations

import argparse
import re
import subprocess
import sys
from dataclasses import dataclass
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[2]

# 一级目录 allowlist。迁移期例外在 §5.8 中已列出的四个之外，追加两个只读数据目录：
# - demo-data：队友交付的课程图谱快照，作为只读基准，迁入 data/fixtures/kg 前不得删改；
# - data：仓库运行数据根（已 gitignore），保留名称给未来 data/fixtures。
TOP_LEVEL_ALLOWED = {
    "backend",
    "frontend",
    "ai-engine",
    "contracts",
    "tools",
    "deploy",
    "data",
    "tests",
    "docs",
    # 迁移期例外（§5.8）：后续批次收敛后删除
    "scripts",
    "calibration",
    "evaluation",
    "ops",
    # 只读基准例外：见文件头说明
    "demo-data",
}

# 产物/运行期目录名：出现在 git 跟踪路径的任何一段都判红。
ARTIFACT_DIR_NAMES = {
    "target",
    "dist",
    "test-results",
    "coverage",
    "playwright-report",
    "node_modules",
    "__pycache__",
    "logs",
    "artifacts",
    ".auth",
    ".pytest_cache",
}

# 文件形态判红：日志与测试结果不进入版本库。
ARTIFACT_FILE_SUFFIXES = (".log",)
ARTIFACT_FILE_PATTERN = re.compile(r"result.*\.json$", re.IGNORECASE)

# 二级目录出现 ARTIFACT/RUNTIME 语义即红（大小写不敏感）。
FORBIDDEN_SECOND_LEVEL = {"artifact", "artifacts", "runtime"}

# 根目录只允许这两个主文档；其余主文档必须进 docs/。
ROOT_MARKDOWN_ALLOWED = {"README.md", "AGENTS.md"}

# docs 内禁止日期主文档（日期型文件会快速腐烂，且与唯一来源冲突）。
DATED_DOC_PATTERN = re.compile(r"^\d{4}[-_]?\d{2}[-_]?\d{2}")

# 前端 src 顶层唯一允许的四个目录；main.ts 已迁 app，故只允许 vite-env 声明在根。
FRONTEND_SRC_DIRS = {"app", "design", "features", "shared"}
FRONTEND_SRC_ROOT_FILES = {"vite-env.d.ts"}
FRONTEND_FORBIDDEN_PREFIXES = (
    "frontend/src/ui/",
    "frontend/src/api/",
    "frontend/src/utils/",
    "frontend/src/types/",
    "frontend/src/constants/",
    "frontend/src/composables/",
    "frontend/src/stores/",
    "frontend/src/bootstrap/",
    "frontend/src/monitoring/",
    "frontend/src/assets/",
    "frontend/src/config/",
    "frontend/src/main.ts",
)

# 后端 Java 包形态：顶层只允许 12 个业务域/共享包；shared 只允许四个横切子目录（§5.11）。
BACKEND_JAVA_TOP_DIRS = {
    "ai", "analytics", "assessment", "communication", "course", "enrollment",
    "governance", "identity", "knowledge", "learning", "shared", "storage",
}
BACKEND_SHARED_DIRS = {"config", "security", "web", "persistence"}

# 资源目录单文件上限；seed-demo 是 Flyway 历史迁移，拆分即改 checksum，故只允许该例外。
MAX_RESOURCE_BYTES = 2 * 1024 * 1024
RESOURCE_SIZE_EXCEPTIONS = {
    "backend/src/main/resources/db/seed-demo/V5__rich_seed_data.sql",
}


@dataclass(frozen=True)
class Violation:
    rule: str
    path: str
    detail: str


def tracked_files(root: Path) -> list[str]:
    """返回 git 跟踪文件（POSIX 相对路径）。用 -z 避免中文路径被 core.quotePath 引号化。"""
    out = subprocess.check_output(
        ["git", "ls-files", "-z"], cwd=root, text=True, encoding="utf-8"
    )
    return [p for p in out.split("\0") if p]


def top_level_violations(files: list[str]) -> list[Violation]:
    out: list[Violation] = []
    seen: set[str] = set()
    for path in files:
        top = path.split("/", 1)[0]
        if "/" not in path:
            continue
        seen.add(top)
    for top in sorted(seen):
        if top not in TOP_LEVEL_ALLOWED:
            out.append(
                Violation(
                    "top-level-allowlist",
                    top,
                    "一级目录不在 §5.8 allowlist；新增目录须先改规范并评审",
                )
            )
    return out


def artifact_violations(files: list[str]) -> list[Violation]:
    out: list[Violation] = []
    for path in files:
        parts = path.split("/")
        for part in parts[:-1]:
            if part.lower() in ARTIFACT_DIR_NAMES:
                out.append(
                    Violation("artifact-dir", path, f"产物/运行期目录名 `{part}` 不应入库")
                )
                break
        basename = parts[-1]
        if basename.endswith(ARTIFACT_FILE_SUFFIXES) or ARTIFACT_FILE_PATTERN.search(
            basename
        ):
            out.append(Violation("artifact-file", path, "日志/测试结果不应入库"))
    return out


def second_level_violations(files: list[str]) -> list[Violation]:
    out: list[Violation] = []
    for path in files:
        parts = path.split("/")
        if len(parts) >= 3 and parts[1].lower() in FORBIDDEN_SECOND_LEVEL:
            out.append(
                Violation(
                    "second-level-artifact",
                    path,
                    f"二级目录 `{parts[1]}` 属于产物/运行期语义，不应入库",
                )
            )
    return out


def capability_violations(files: list[str]) -> list[Violation]:
    """同一能力只允许一个可运行包；旧 python-services 已删除，不允许复活。"""
    out: list[Violation] = []
    if any(p == "python-services" or p.startswith("python-services/") for p in files):
        out.append(
            Violation("single-capability-package", "python-services", "旧引擎目录不得复活")
        )
    packages = {
        p.split("/")[2]
        for p in files
        if p.startswith("ai-engine/src/") and len(p.split("/")) > 3
    }
    allowed = {"aicourse_ai"}
    for pkg in sorted(packages - allowed):
        out.append(
            Violation(
                "single-capability-package",
                f"ai-engine/src/{pkg}",
                "ai-engine 只允许 aicourse_ai 一个可运行包",
            )
        )
    for pkg in sorted(allowed - packages):
        out.append(
            Violation(
                "single-capability-package",
                f"ai-engine/src/{pkg}",
                "缺少唯一能力包 aicourse_ai",
            )
        )
    return out


def resource_size_violations(root: Path, files: list[str]) -> list[Violation]:
    out: list[Violation] = []
    for path in files:
        if not path.startswith("backend/src/main/resources/"):
            continue
        if path in RESOURCE_SIZE_EXCEPTIONS:
            continue
        full = root / path
        if full.is_file() and full.stat().st_size > MAX_RESOURCE_BYTES:
            out.append(
                Violation(
                    "resource-size",
                    path,
                    "src/main/resources 单文件超过 2MB；种子应放 data/fixtures 或走外部挂载",
                )
            )
    return out


def doc_violations(files: list[str]) -> list[Violation]:
    out: list[Violation] = []
    for path in files:
        if not path.endswith(".md"):
            continue
        if "/" not in path:
            if path not in ROOT_MARKDOWN_ALLOWED:
                out.append(
                    Violation("root-main-doc", path, "根目录只允许 README.md / AGENTS.md")
                )
            continue
        if path.startswith("docs/") and DATED_DOC_PATTERN.match(path.rsplit("/", 1)[-1]):
            out.append(
                Violation("dated-main-doc", path, "docs 内不得新增日期主文档")
            )
    return out


def frontend_violations(files: list[str]) -> list[Violation]:
    out: list[Violation] = []
    for path in files:
        if path.startswith(FRONTEND_FORBIDDEN_PREFIXES):
            out.append(
                Violation(
                    "frontend-target-tree",
                    path,
                    "旧前端平铺目录/入口不得复活；应落 app/design/features/shared",
                )
            )
    src_files = [p for p in files if p.startswith("frontend/src/") and p != "frontend/src/"]
    dirs = {p.split("/")[2] for p in src_files if len(p.split("/")) > 3}
    for d in sorted(dirs - FRONTEND_SRC_DIRS):
        out.append(
            Violation(
                "frontend-target-tree",
                f"frontend/src/{d}",
                "frontend/src 顶层只允许 app/design/features/shared",
            )
        )
    root_entries = {p.split("/")[2] for p in src_files if len(p.split("/")) == 3}
    for e in sorted(root_entries - FRONTEND_SRC_DIRS - FRONTEND_SRC_ROOT_FILES):
        out.append(
            Violation(
                "frontend-target-tree",
                f"frontend/src/{e}",
                "frontend/src 根只允许 app/design/features/shared 与 vite-env.d.ts",
            )
        )
    return out


def backend_package_violations(files: list[str]) -> list[Violation]:
    """后端 Java 顶层包与 shared 子目录必须符合 §5.11。"""
    out: list[Violation] = []
    prefix = "backend/src/main/java/com/aicourse/"
    for path in files:
        if not path.startswith(prefix):
            continue
        parts = path[len(prefix):].split("/")
        if len(parts) < 2:
            continue
        top = parts[0]
        if top not in BACKEND_JAVA_TOP_DIRS:
            out.append(
                Violation(
                    "backend-package",
                    path,
                    "顶层只允许 12 个业务域/共享包；技术横切包不得复活",
                )
            )
            continue
        if top == "shared" and len(parts) >= 3:
            sub = parts[1]
            if sub not in BACKEND_SHARED_DIRS:
                out.append(
                    Violation(
                        "backend-package",
                        path,
                        "shared 只允许 config/security/web/persistence",
                    )
                )
    return out


def check(root: Path, files: list[str]) -> list[Violation]:
    violations: list[Violation] = []
    violations += top_level_violations(files)
    violations += artifact_violations(files)
    violations += second_level_violations(files)
    violations += capability_violations(files)
    violations += resource_size_violations(root, files)
    violations += doc_violations(files)
    violations += frontend_violations(files)
    violations += backend_package_violations(files)
    return violations


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="全仓目录结构守卫")
    parser.add_argument("--root", default=str(REPO_ROOT), help="仓库根目录")
    parser.add_argument("--verbose", action="store_true", help="打印检查面统计")
    args = parser.parse_args(argv)
    root = Path(args.root).resolve()

    try:
        files = tracked_files(root)
    except (subprocess.CalledProcessError, FileNotFoundError) as exc:
        print(f"[structure] 无法读取 git 跟踪文件：{exc}", file=sys.stderr)
        return 2

    violations = check(root, files)
    if args.verbose:
        print(f"[structure] 检查 {len(files)} 个跟踪文件，{len(violations)} 条违规")
    if violations:
        for v in violations:
            print(f"FAIL [{v.rule}] {v.path}: {v.detail}", file=sys.stderr)
        return 1
    print(f"[structure] 通过：{len(files)} 个跟踪文件符合目录分级")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
