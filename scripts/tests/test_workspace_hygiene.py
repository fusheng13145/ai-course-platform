# -*- coding: utf-8 -*-
"""仓库根清洁守卫：测试/构建日志与 e2e 结果不得落在仓库根或源码目录。

背景：历史批次把 `mvn test`、`npm run test` 的输出用 shell 重定向写到仓库根
（`backend-*-test.log`、`frontend-*-run.err.log` 等），一次全量跑完根目录堆 59 个
日志约 22MB，只能手工清；`e2e_security_verify.py` 又用相对路径写结果 JSON，
在根目录跑一次就留一个文件。约定改成：所有测试产物写 `logs/test-runs/`
（已被 `.gitignore` 忽略），并由本文件把"根目录/源码目录出现日志"变成可复跑的红灯。

检测函数与断言分开写，保证"检测器能抓住人造违规"这条阴性对照可被验证。
"""
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RESULT_PATTERN = re.compile(r"^e2e_[A-Za-z0-9_]*result\.json$")


def offending_artifacts(names):
    """按文件名判定是否属于"不该出现在仓库根/源码目录"的测试产物。"""
    bad = []
    for name in names:
        if name.endswith(".log") or RESULT_PATTERN.match(name):
            bad.append(name)
    return bad


def test_detector_catches_planted_violations():
    """阴性对照：先证明检测器抓得住人造违规，否则下面的"真实仓库为空"没有意义。"""
    assert offending_artifacts([
        "backend-full-test.log",
        "frontend-p15-run.err.log",
        "e2e_security_result.json",
        "e2e_stress_result.json",
    ]) == [
        "backend-full-test.log",
        "frontend-p15-run.err.log",
        "e2e_security_result.json",
        "e2e_stress_result.json",
    ]


def test_detector_keeps_normal_repo_files_green():
    """阳性对照的反面：正常源码/文档不能被误判，否则守卫会逼人放宽规则。"""
    assert offending_artifacts([
        "AGENTS.md", "pom.xml", "start.bat", "e2e_security_verify.py",
        "study-overview.json", "analysis.md.log.md",
    ]) == []


def test_repo_root_has_no_test_artifacts():
    assert offending_artifacts([p.name for p in ROOT.iterdir() if p.is_file()]) == []


def test_e2e_source_dir_has_no_result_json():
    e2e_dir = ROOT / "scripts" / "e2e"
    assert offending_artifacts([p.name for p in e2e_dir.iterdir() if p.is_file()]) == []


RUNTIME_DIRS = {"sentinel-rules", "backups"}


def offending_runtime_dirs(names):
    """运行期目录只允许留在进程工作目录或 data 根，不得出现在仓库根。"""
    return [name for name in names if name in RUNTIME_DIRS]


def test_runtime_dir_detector_catches_root_copy():
    """阴性对照：检测器要抓得住"根目录又生成了一份"。"""
    assert offending_runtime_dirs(["sentinel-rules", "backups", "backend", "docs"]) == [
        "sentinel-rules", "backups",
    ]


def test_repo_root_has_no_runtime_dirs():
    """根目录 sentinel-rules/ 与 backups/ 都是历史误落点：前者误入库（bb8531d6），
    后者是一次性迁移 dump（已迁冷备根 data/backups）。运行期数据只在 backend/ 或 data/ 下。"""
    assert offending_runtime_dirs([p.name for p in ROOT.iterdir() if p.is_dir()]) == []
