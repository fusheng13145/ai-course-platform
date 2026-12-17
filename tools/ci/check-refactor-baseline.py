#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""重构棘轮：legacy 拓扑引用与大文件只许减不许增。

为什么需要它
------------
全栈重构最大的风险不是改错一行，而是**改到一半时旧路径又长回来**：
legacy 端口（8001/8501/8002/8003）被新脚本重新引用、巨型视图继续膨胀，
单测全绿也发现不了——它们只验证行为，不验证结构在收敛。

本工具把"重构进度不可倒退"变成一条可复跑的读数：
  - `legacy_ports`：每个源码文件里 legacy 端口出现的次数，新增文件或次数增长即失败；
  - `large_files`：≥40KB 的源码文件及其字节数，新增超大文件或增长超过 20% 即失败；
  - `structural_counts`：Controller / Service / 视图等结构计数，只做趋势提示，不阻断。

基线只在**经过验证的重构批次**后显式 `--write` 更新；日常 CI/本地检查用 `--check`。
不扫 `docs/`、`data/`、`logs/`、构建产物与 `.auth` 夹具：文档可以记录历史端口，
运行期数据与凭据不属于源码结构。

用法
----
    python tools/ci/check-refactor-baseline.py            # 检查（默认）
    python tools/ci/check-refactor-baseline.py --write    # 重构批次验收后刷新基线
    python tools/ci/check-refactor-baseline.py --json     # 机器可读
    python tools/ci/check-refactor-baseline.py --root .   # 指定仓库根（测试用）

退出码：0=无违规；1=有新增/增长。只依赖标准库。
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BASELINE_NAME = "refactor-baseline.json"

SCAN_ROOTS = (
    "backend/src",
    "frontend/src",
    "frontend/e2e",
    "ai-engine/src",
    "ai-engine/tests",
    "scripts",
)
EXCLUDE_DIRS = {
    "__pycache__",
    "node_modules",
    "target",
    "dist",
    "test-results",
    ".auth",
    ".git",
    "data",
    "logs",
    "backups",
    "calibration",
    "docs",
    ".venv",
    "venv",
    "env",
    "site-packages",
    ".mypy_cache",
    ".pytest_cache",
}
SELF_EXCLUDE = {
    "tools/ci/check-refactor-baseline.py",
    "tools/ci/refactor-baseline.json",
    "tools/tests/test_refactor_baseline.py",
}

LEGACY_RE = re.compile(r"\b(?:8001|8501|8502|8003)\b")
LARGE_FILE_BYTES = 40 * 1024
GROWTH_TOLERANCE = 0.20
# 只对代码与配置计"超大文件"：图片、字体、图标等资产不参与结构棘轮。
CODE_SUFFIXES = {
    ".java",
    ".vue",
    ".ts",
    ".js",
    ".py",
    ".css",
    ".scss",
    ".xml",
    ".yaml",
    ".yml",
}


def rel(path: Path, root: Path) -> str:
    return path.relative_to(root).as_posix()


def iter_source_files(root: Path):
    """遍历源码文件；目录剪枝后逐文件判断，避免把构建产物算进结构读数。"""
    for scan_root in SCAN_ROOTS:
        base = root / scan_root
        if not base.exists():
            continue
        for dirpath, dirnames, filenames in os.walk(base):
            dirnames[:] = [d for d in dirnames if d not in EXCLUDE_DIRS]
            for name in filenames:
                path = Path(dirpath) / name
                if rel(path, root) in SELF_EXCLUDE:
                    continue
                yield path


def count_java(root: Path, *parts: str) -> int:
    base = root.joinpath(*parts)
    if not base.exists():
        return 0
    return sum(1 for _ in base.rglob("*.java"))


def count_files(root: Path, *parts: str, suffix: str) -> int:
    base = root.joinpath(*parts)
    if not base.exists():
        return 0
    return sum(1 for _ in base.rglob(f"*{suffix}"))


def structural_counts(root: Path) -> dict:
    """结构计数只做趋势提示：重构期允许功能新增，硬棘轮只钉 legacy 与大文件。"""
    backend = root / "backend" / "src" / "main" / "java" / "com" / "aicourse"
    service = backend / "service"
    return {
        "backend_java_main": count_files(root, "backend", "src", "main", "java", suffix=".java"),
        "backend_java_test": count_files(root, "backend", "src", "test", "java", suffix=".java"),
        "backend_controllers": count_java(root, "backend", "src", "main", "java", "com", "aicourse", "controller"),
        "backend_service_interfaces": sum(
            1 for p in service.glob("*.java") if p.is_file()
        ) if service.exists() else 0,
        "backend_service_impls": count_java(
            root, "backend", "src", "main", "java", "com", "aicourse", "service", "impl"
        ),
        "backend_components": count_java(
            root, "backend", "src", "main", "java", "com", "aicourse", "service", "component"
        ),
        "backend_vos": sum(
            1
            for d in (backend.glob("**/vo"))
            if d.is_dir()
            for _ in d.glob("*.java")
        ),
        "backend_dtos": sum(
            1
            for d in (backend.glob("**/dto"))
            if d.is_dir()
            for _ in d.glob("*.java")
        ),
        "backend_entities": sum(
            1
            for d in (backend.glob("**/entity"))
            if d.is_dir()
            for _ in d.glob("*.java")
        ),
        "backend_mappers": count_java(
            root, "backend", "src", "main", "java", "com", "aicourse", "mapper"
        ),
        "frontend_vue_total": count_files(root, "frontend", "src", suffix=".vue"),
        "frontend_views": count_files(root, "frontend", "src", "ui", "views", suffix=".vue"),
        "frontend_components": count_files(root, "frontend", "src", "ui", "components", suffix=".vue"),
    }


def scan(root: Path) -> dict:
    legacy_ports: dict[str, int] = {}
    large_files: dict[str, int] = {}
    for path in iter_source_files(root):
        try:
            text = path.read_text(encoding="utf-8", errors="replace")
        except OSError:
            continue
        hits = len(LEGACY_RE.findall(text))
        if hits:
            legacy_ports[rel(path, root)] = hits
        if path.suffix.lower() not in CODE_SUFFIXES:
            continue
        size = path.stat().st_size
        if size >= LARGE_FILE_BYTES:
            large_files[rel(path, root)] = size
    return {
        "legacy_ports": dict(sorted(legacy_ports.items())),
        "large_files": dict(sorted(large_files.items())),
        "structural_counts": structural_counts(root),
    }


def baseline_path(root: Path) -> Path:
    return root / "tools" / "ci" / BASELINE_NAME


def load_baseline(root: Path) -> dict:
    path = baseline_path(root)
    if not path.exists():
        raise FileNotFoundError(f"缺少重构基线：{path}；先运行 --write 生成并提交")
    return json.loads(path.read_text(encoding="utf-8"))


def check(baseline: dict, current: dict) -> dict:
    """返回违规 / 提示 / 收敛进度；只对 legacy 与大文件硬判。"""
    violations: list[str] = []
    warnings: list[str] = []
    removed: list[str] = []
    shrunk: list[str] = []

    base_ports = baseline.get("legacy_ports", {})
    for path, count in current["legacy_ports"].items():
        base = base_ports.get(path)
        if base is None:
            violations.append(f"新增 legacy 端口引用：{path}（{count} 处）")
        elif count > base:
            violations.append(f"legacy 端口引用增长：{path} {base}→{count}")
        elif count < base:
            shrunk.append(f"{path} {base}→{count}")
    removed = sorted(p for p in base_ports if p not in current["legacy_ports"])

    base_large = baseline.get("large_files", {})
    for path, size in current["large_files"].items():
        base = base_large.get(path)
        if base is None:
            violations.append(f"新增超大文件：{path}（{size / 1024:.1f}KB）")
        elif size > base * (1 + GROWTH_TOLERANCE):
            violations.append(
                f"超大文件增长超过 {int(GROWTH_TOLERANCE * 100)}%：{path} "
                f"{base / 1024:.1f}KB→{size / 1024:.1f}KB"
            )

    base_counts = baseline.get("structural_counts", {})
    for key, value in current["structural_counts"].items():
        base = base_counts.get(key)
        if base is not None and value > base:
            warnings.append(f"{key} 增长：{base}→{value}（结构趋势提示，不阻断）")

    return {"violations": violations, "warnings": warnings, "removed": removed, "shrunk": shrunk}


def report(result: dict, current: dict, as_json: bool) -> None:
    if as_json:
        print(json.dumps(result, ensure_ascii=False, indent=2))
        return
    print(f"legacy 端口引用文件：{len(current['legacy_ports'])} 个")
    print(f"超大文件（≥{LARGE_FILE_BYTES // 1024}KB）：{len(current['large_files'])} 个")
    if result["removed"]:
        print(f"\n已收敛（基线中存在、当前已消失）：{len(result['removed'])} 个")
        for path in result["removed"]:
            print(f"  - {path}")
    if result["shrunk"]:
        print(f"\n引用下降：{len(result['shrunk'])} 个")
        for item in result["shrunk"]:
            print(f"  - {item}")
    if result["warnings"]:
        print(f"\n结构趋势提示：{len(result['warnings'])} 条")
        for item in result["warnings"]:
            print(f"  ~ {item}")
    if result["violations"]:
        print(f"\n违规：{len(result['violations'])} 条")
        for item in result["violations"]:
            print(f"  ! {item}")
    else:
        print("\n通过：legacy 引用与超大文件均未倒退。")


def write_baseline(root: Path) -> None:
    data = scan(root)
    data = {
        "version": 1,
        "generated_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "note": "重构棘轮基线；只在通过验证的重构批次后 --write 更新。",
        **data,
    }
    path = baseline_path(root)
    # 显式 newline="\n"：Windows 文本模式的默认换行翻译会把基线写成 CRLF，
    # 与仓库 LF 约定冲突（每次 --write 都产生整文件 diff）。
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n",
                    encoding="utf-8", newline="\n")
    print(f"已写入基线：{path}")
    print(f"  legacy 端口引用文件 {len(data['legacy_ports'])} 个")
    print(f"  超大文件 {len(data['large_files'])} 个")
    print(f"  结构计数 {len(data['structural_counts'])} 项")


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="重构棘轮：legacy 引用与大文件只许减不许增")
    parser.add_argument("--write", action="store_true", help="刷新基线（重构批次验收后使用）")
    parser.add_argument("--json", action="store_true", help="机器可读输出")
    parser.add_argument("--root", default=str(ROOT), help="仓库根目录（默认脚本上级）")
    args = parser.parse_args(argv)
    root = Path(args.root).resolve()

    if args.write:
        write_baseline(root)
        return 0

    try:
        baseline = load_baseline(root)
    except FileNotFoundError as exc:
        print(str(exc), file=sys.stderr)
        return 1
    current = scan(root)
    result = check(baseline, current)
    report(result, current, args.json)
    return 1 if result["violations"] else 0


if __name__ == "__main__":
    sys.exit(main())
