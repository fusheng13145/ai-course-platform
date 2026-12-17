# -*- coding: utf-8 -*-
"""文档事实块与口径登记的守卫（事实可执行化）。

背景：结构计数、迁移清单、默认运行布局长期由人抄进多份文档，代码一变就失真。
2026-12-04 实测：文档写 622 main Java / 71 Controller / 519 映射 / 61 表 / 14 spec，
实际 743 / 72 / 547 / 68 / 15。本文件把「文档 == audit-stats 读数」变成可复跑判据。

形态类断言一律带**阴性对照**：先证明检测器能抓住人造违规，再断言真实仓库零违规。
"""
from __future__ import annotations

import importlib.util
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


def _load(rel: str, name: str):
    spec = importlib.util.spec_from_file_location(name, ROOT / rel)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


audit_stats = _load("tools/ci/audit-stats.py", "audit_stats")
start_all = _load("tools/ops/start-all.py", "start_all_doc_facts")

# 迁移空洞登记：缺号不一定是丢失。V5/V6 能在 git 历史里找到被删除的种子迁移
# （`git log --diff-filter=D -- backend/src/main/resources/db/migration`），V7/V22 从未创建。
# 新增空洞必须在此登记并写明原因，否则视为可能丢文件。
REGISTERED_MIGRATION_GAPS = {"V5", "V6", "V7", "V22"}

# 开关口径分歧登记：yaml 缺省与 .env.example 显式值不同。差异本身不判错，
# 但必须显式登记——否则改默认值不会有人发现。
# - DG_RAG_ENABLED：yaml 缺省 false（未配置即不调用文档图谱，缺失自动降级为纯知识库/纯 LLM），
#   .env.example true（开发模板要跑 hub 全能力）。
# - DEMO_ACCOUNTS_ENABLED：yaml 缺省 true（本地开发保留演示账号），.env.example false（模板面向部署）。
#   生产不受影响：application-prod.yml 显式写死 false，且 true 与 prod 共存时初始化器 fail-fast；
#   因此「缺省 true 会带弱口令上线」不成立，不要把它当成待修的安全洞。
REGISTERED_DIVERGENCES = {
    "DG_RAG_ENABLED": ("false", "true"),
    "DEMO_ACCOUNTS_ENABLED": ("true", "false"),
}


def test_facts_block_matches_audit_readings():
    """生成块必须与当前读数逐字一致；过期就报错并给出重生成命令。"""
    d = audit_stats.audit()
    block = audit_stats.render_facts_block(d)
    doc = (ROOT / audit_stats.FACTS_DOC).read_text(encoding="utf-8")
    assert audit_stats.replace_facts_block(doc, block) == doc, (
        "docs/项目手册.md §8 事实块已过期；"
        "执行 python tools/ci/audit-stats.py --write-docs 重新生成"
    )


def test_detector_catches_stale_block():
    """阴性对照：把块里的真实数字改掉，检测器必须判为不一致。"""
    d = audit_stats.audit()
    block = audit_stats.render_facts_block(d)
    doc = (ROOT / audit_stats.FACTS_DOC).read_text(encoding="utf-8")
    probe = f"**{d['backend_main_java']}**"
    assert probe in block, "生成块里找不到 main Java 读数，渲染口径已变"
    stale = block.replace(probe, "**-1**", 1)
    assert audit_stats.replace_facts_block(doc, stale) != doc


def test_missing_markers_are_reported():
    """标记缺失时返回 None，绝不猜位置插入。"""
    assert audit_stats.replace_facts_block("没有任何标记的文本", "x") is None


def test_migration_gaps_are_registered():
    files = [str(p) for p in (ROOT / "backend/src/main/resources/db/migration").glob("*.sql")]
    versions = audit_stats.migration_versions(files)
    assert versions and versions == sorted(versions), "迁移版本解析失败或未排序"
    gaps = {f"V{v}" for v in audit_stats.migration_gaps(versions)}
    assert gaps == REGISTERED_MIGRATION_GAPS, (
        f"迁移空洞变化：{sorted(gaps ^ REGISTERED_MIGRATION_GAPS)}；"
        "新缺号可能是文件丢失，确认原因后在本文件登记"
    )


def test_gap_detector_catches_missing_version():
    """阴性对照：人造空洞必须被抓到，无空洞时不得误报。"""
    assert audit_stats.migration_gaps([1, 2, 4]) == [3]
    assert audit_stats.migration_gaps([1, 2, 3]) == []


def test_config_divergences_are_registered():
    actual = {k: (v["yaml"], v["example"])
              for k, v in audit_stats.config_divergences(str(ROOT)).items()}
    assert actual == REGISTERED_DIVERGENCES, (
        "开关口径分歧变化；确认是有意为之后更新 REGISTERED_DIVERGENCES 并写明原因"
    )


def test_divergence_detector_flags_unregistered_switch(tmp_path):
    """阴性对照：合成项目里制造一处 yaml/example 不一致，检测器必须报出来。"""
    (tmp_path / "backend/src/main/resources").mkdir(parents=True)
    (tmp_path / ".env.example").write_text("FT_ENABLED=true\n", encoding="utf-8")
    (tmp_path / "backend/src/main/resources/application.yaml").write_text(
        "fine-tune:\n  enabled: ${FT_ENABLED:false}\n", encoding="utf-8")
    assert audit_stats.config_divergences(str(tmp_path)) == {
        "FT_ENABLED": {"yaml": "false", "example": "true"}
    }


def test_effective_tables_excludes_retired_only(tmp_path):
    """V1 的 `DROP TABLE IF EXISTS` 是重建前置，不能记成退役；后续 DROP 才算。"""
    v1 = tmp_path / "V1__a.sql"
    v2 = tmp_path / "V2__b.sql"
    v1.write_text(
        "DROP TABLE IF EXISTS ghost;\nCREATE TABLE keep_me (id INT);\nCREATE TABLE ghost (id INT);\n",
        encoding="utf-8")
    v2.write_text("DROP TABLE ghost;\n", encoding="utf-8")
    live, retired = audit_stats.effective_tables([str(v1), str(v2)])
    assert live == {"keep_me"}
    assert retired == {"ghost"}


def test_demo_accounts_default_matches_java_fallback():
    """同一开关的 yaml 缺省与 Java `@Value` 兜底不得分叉。

    两处各写一份默认值最容易漂：只改 yaml 时 Java 兜底仍在，属性缺失场景行为不变却没人知道；
    只改 Java 时 yaml 永远覆盖它，兜底成了死代码。
    """
    yaml_default = audit_stats.parse_yaml_defaults(
        ROOT / "backend/src/main/resources/application.yaml")["DEMO_ACCOUNTS_ENABLED"]
    java = (ROOT / "backend/src/main/java/com/aicourse/shared/config/"
            "DemoAccountHardeningInitializer.java").read_text(encoding="utf-8")
    assert f"${{app.demo-accounts.enabled:{yaml_default}}}" in java, (
        "application.yaml 的 DEMO_ACCOUNTS_ENABLED 缺省与 @Value 兜底不一致：改一处必须同批改另一处"
    )


def test_default_layout_port_is_documented():
    """默认布局端口必须来自启动器源码，且出现在生成块里。"""
    assert "hub" in start_all.PORTS
    assert audit_stats.parse_start_all_ports(str(ROOT)) == start_all.PORTS
    block = audit_stats.render_facts_block(audit_stats.audit())
    assert f":{start_all.PORTS['hub']}" in block
