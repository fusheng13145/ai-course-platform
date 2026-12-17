#!/usr/bin/env python3
"""从 4178 生产快照重算 K-02 教学可用性问题的逐条清单，生成教师/负责人裁决表。
仅读取生产快照（tools/evaluation/source/computer-network-4178），不改数据包。
输出：
  docs/operations/active/kg-adjudication-4178.md
  tools/evaluation/kg-adjudication-4178.csv
所有“教师判定”栏留空；AI 建议列仅为参考，不构成裁决。
"""
from __future__ import annotations

import csv
import importlib.util
import json
from collections import Counter, defaultdict
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PKG = ROOT / "tools" / "evaluation" / "source" / "computer-network-4178"
SCRIPT = ROOT / "tools" / "db" / "kg-quality-report.py"
OUT_MD = ROOT / "docs" / "operations" / "active" / "kg-adjudication-4178.md"
OUT_CSV = ROOT / "tools" / "evaluation" / "kg-adjudication-4178.csv"

NOISE_HINTS = {"格式", "服务", "分组", "协议", "网络", "数据", "路由", "消息", "线路", "接口", "系统"}


def load_module():
    spec = importlib.util.spec_from_file_location("kg_quality_report", SCRIPT)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def main() -> None:
    mod = load_module()
    pkg = mod.load_package(PKG)
    report = mod.analyze_package(pkg)
    issues = {i["code"]: i for i in report["issues"]}

    nodes = pkg["nodes"]
    rels = pkg["relations"]
    cps = pkg["chapter_points"]
    chapters = {c["id"]: c["title"] for c in pkg["chapters"]}
    node_by_id = {n["id"]: n for n in nodes if n["id"] is not None}
    leaf_types = mod.LEAF_TYPES

    # 1) 未挂接叶子知识点
    belongs_targets = defaultdict(set)
    for r in rels:
        if r["type"] == "BELONGS_TO" and r["source_id"] is not None and r["target_id"] is not None:
            belongs_targets[r["source_id"]].add(r["target_id"])
    cp_point_ids = {cp["point_id"] for cp in cps if cp["point_id"] is not None}
    unattached = [
        n for n in nodes
        if n["type"] in leaf_types and n["id"] not in cp_point_ids and not belongs_targets.get(n["id"])
    ]

    # 2) BELONGS_TO 目标非章节/模块
    bad_belongs = []
    for r in rels:
        if r["type"] == "BELONGS_TO" and r["source_id"] is not None and r["target_id"] is not None:
            t = node_by_id.get(r["target_id"])
            if t is not None and t["type"] not in {"CHAPTER", "MODULE"}:
                bad_belongs.append(r)

    # 3) 语义孤立叶子
    sem_degree = Counter()
    for r in rels:
        if r["type"] in mod.SEMANTIC_TYPES:
            if r["source_id"] is not None:
                sem_degree[r["source_id"]] += 1
            if r["target_id"] is not None:
                sem_degree[r["target_id"]] += 1
    isolated = [n for n in nodes if n["type"] in leaf_types and sem_degree.get(n["id"], 0) == 0]

    # 4) 跨类型同名
    by_name = defaultdict(list)
    for n in nodes:
        if n["name"]:
            by_name[n["name"]].append(n)
    dup_cross = {name: group for name, group in by_name.items() if len({n["type"] for n in group}) > 1}

    # 5) 章节级先修边
    chap_prereq = [
        r for r in rels
        if r["type"] == "PREREQUISITE"
        and node_by_id.get(r["source_id"], {}).get("type") == "CHAPTER"
        and node_by_id.get(r["target_id"], {}).get("type") == "CHAPTER"
    ]

    checks = {
        "NODE_UNATTACHED": len(unattached),
        "BELONGS_TO_NON_CHAPTER": len(bad_belongs),
        "NODE_SEMANTIC_ISOLATED": len(isolated),
        "NAME_DUPLICATE_CROSS_TYPE": len(dup_cross),
        "CHAPTER_LEVEL_PREREQ": len(chap_prereq),
    }
    report_path = PKG / "quality-report.json"
    disk_issues = {}
    if report_path.is_file():
        disk_issues = {i["code"]: i["count"] for i in json.loads(report_path.read_text(encoding="utf-8"))["issues"]}
    for code, cnt in checks.items():
        assert issues.get(code, {}).get("count", 0) == cnt, (code, cnt, issues.get(code, {}).get("count", 0))
        if report_path.is_file():
            assert disk_issues.get(code, 0) == cnt, (code, cnt, disk_issues.get(code, 0), str(report_path))

    def hint_unattached(n):
        if len(n["name"]) <= 3 or n["name"] in NOISE_HINTS:
            return "AI参考：名称过短/过泛，建议教师判断是否下线或合并"
        return "AI参考：建议教师指定所属章节并补挂；若无教学价值则下线"

    rows = []
    for n in sorted(unattached, key=lambda x: x["id"] or 0):
        rows.append(["NODE_UNATTACHED", "P1", "知识点", str(n["id"]), n["name"], n["type"] or "",
                     f"parent={n['parent_id']}", hint_unattached(n)])
    for r in sorted(bad_belongs, key=lambda x: x["id"] or 0):
        s = node_by_id.get(r["source_id"], {})
        t = node_by_id.get(r["target_id"], {})
        rows.append(["BELONGS_TO_NON_CHAPTER", "P1", "关系", str(r["id"]),
                     s.get("name", str(r["source_id"])), t.get("name", str(r["target_id"])),
                     f"target_type={t.get('type')}", "AI参考：把该 BELONGS_TO 改指所属 CHAPTER/MODULE，或删除此边"])
    for n in sorted(isolated, key=lambda x: x["id"] or 0):
        rows.append(["NODE_SEMANTIC_ISOLATED", "P1", "知识点", str(n["id"]), n["name"], n["type"] or "",
                     "无 PREREQUISITE/RELATED/CONTAINS 边", "AI参考：补语义边；若为抽取噪声/过泛词建议下线"])
    for name, group in sorted(dup_cross.items()):
        rows.append(["NAME_DUPLICATE_CROSS_TYPE", "P2", "知识点组",
                     ",".join(str(x["id"]) for x in group), name,
                     "/".join(x["type"] for x in group), "同名不同节点类型",
                     "AI参考：如模块与章节同名属正常结构可保留；同义重复则合并"])
    for r in sorted(chap_prereq, key=lambda x: x["id"] or 0):
        s = node_by_id.get(r["source_id"], {})
        t = node_by_id.get(r["target_id"], {})
        rows.append(["CHAPTER_LEVEL_PREREQ", "P2", "关系", str(r["id"]), s.get("name", ""), t.get("name", ""),
                     "章节→章节 PREREQUISITE", "AI参考：若确为章节顺序则保留并标为章节级，不参与知识点掌握度计算"])

    OUT_CSV.parent.mkdir(parents=True, exist_ok=True)
    with OUT_CSV.open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(["问题代码", "级别", "对象", "ID", "源/名称", "目标/类型", "证据/位置", "AI参考处理", "教师判定", "教师备注/签字/日期"])
        for row in rows:
            w.writerow(row + ["", ""])

    p1_issues = [i for i in report["issues"] if i["severity"] == "P1"]
    p2_issues = [i for i in report["issues"] if i["severity"] == "P2"]
    p1_text = " + ".join(str(i["count"]) for i in p1_issues) or "0"
    p2_text = " + ".join(str(i["count"]) for i in p2_issues) or "0"
    desc = {
        "NODE_UNATTACHED": "叶子知识点未挂接任何章节",
        "BELONGS_TO_NON_CHAPTER": "BELONGS_TO 目标不是 CHAPTER/MODULE",
        "NODE_SEMANTIC_ISOLATED": "语义图中孤立（无先修/相关/包含边）",
        "NAME_DUPLICATE_CROSS_TYPE": "跨类型同名节点组",
        "CHAPTER_LEVEL_PREREQ": "章节→章节先修边",
    }
    p1_code_count = len(p1_issues)
    p2_code_count = len(p2_issues)
    pkg_rel = PKG.relative_to(ROOT).as_posix()
    report_rel = report_path.relative_to(ROOT).as_posix() if report_path.is_file() else pkg_rel + "/quality-report.json"
    lines = [
        "# 《计算机网络》4178 图谱 P1/P2 逐条裁决清单（供教师/负责人打勾）",
        "",
        f"> 生成时间：{date.today().isoformat()}｜脚本：`tools/evaluation/kg-adjudication-4178.py`",
        f"> 数据源：`{pkg_rel}/`（生产快照只读，本次未改动）",
        f"> 与质量报告一致性已校验：P1 {p1_code_count} 类共 {p1_text} 条，P2 {p2_code_count} 类共 {p2_text} 条，与 `{report_rel}` 计数一致。",
        "> **AI 参考处理列只是建议，不是教师裁决**；教师需在“教师判定”栏填写（如：补挂/下线/改边/删除/保留），签字后清单才可作为 K-02 验收证据。",
        "",
        "## 汇总",
        "",
        "| 问题代码 | 级别 | 条数 | 说明 |",
        "| --- | --- | ---: | --- |",
    ]
    for issue in report["issues"]:
        if issue["count"] > 0:
            lines.append(f"| {issue['code']} | {issue['severity']} | {issue['count']} | {desc.get(issue['code'], issue.get('message', ''))} |")
    lines.append("")

    def table(title, header, data):
        ncols = header.count("|") - 1
        out = [f"## {title}", "", header, "| " + " | ".join(["---"] * ncols) + " |"]
        out += data
        out.append("")
        return out

    section_no = 1
    if unattached:
        lines += table(
            f"{'一二三四五六'[section_no - 1]}、未挂接章节的知识点（{len(unattached)} 条）",
            "| # | 知识点ID | 名称 | 类型 | 父ID | AI参考处理 | 教师判定 | 备注 |",
            [f"| {i} | {n['id']} | {n['name']} | {n['type']} | {n['parent_id']} | {hint_unattached(n)} |  |  |"
             for i, n in enumerate(sorted(unattached, key=lambda x: x["id"] or 0), 1)],
        )
        section_no += 1
    if bad_belongs:
        lines += table(
            f"{'一二三四五六'[section_no - 1]}、BELONGS_TO 目标非章节/模块（{len(bad_belongs)} 条）",
            "| # | 关系ID | 源 -> 目标 | 目标类型 | AI参考处理 | 教师判定 | 备注 |",
            [f"| {i} | {r['id']} | {node_by_id.get(r['source_id'], {}).get('name', r['source_id'])} -> "
             f"{node_by_id.get(r['target_id'], {}).get('name', r['target_id'])} | "
             f"{node_by_id.get(r['target_id'], {}).get('type')} | AI参考：改指所属章节/模块或删除此边 |  |  |"
             for i, r in enumerate(sorted(bad_belongs, key=lambda x: x["id"] or 0), 1)],
        )
        section_no += 1
    if isolated:
        lines += table(
            f"{'一二三四五六'[section_no - 1]}、语义孤立的叶子知识点（{len(isolated)} 条）",
            "| # | 知识点ID | 名称 | 类型 | AI参考处理 | 教师判定 | 备注 |",
            [f"| {i} | {n['id']} | {n['name']} | {n['type']} | AI参考：补语义边或下线 |  |  |"
             for i, n in enumerate(sorted(isolated, key=lambda x: x["id"] or 0), 1)],
        )
        section_no += 1
    if dup_cross:
        lines += table(
            f"{'一二三四五六'[section_no - 1]}、跨类型同名节点（{len(dup_cross)} 组）",
            "| # | 名称 | 节点 | AI参考处理 | 教师判定 | 备注 |",
            [f"| {i} | {name} | " + "、".join(f"{x['id']}({x['type']})" for x in group) +
             " | AI参考：确认是否正常模块/章节结构或合并 |  |  |"
             for i, (name, group) in enumerate(sorted(dup_cross.items()), 1)],
        )
        section_no += 1
    if chap_prereq:
        lines += table(
            f"{'一二三四五六'[section_no - 1]}、章节级先修边（{len(chap_prereq)} 条）",
            "| # | 关系ID | 源章节 -> 目标章节 | AI参考处理 | 教师判定 | 备注 |",
            [f"| {i} | {r['id']} | {node_by_id.get(r['source_id'], {}).get('name')} -> "
             f"{node_by_id.get(r['target_id'], {}).get('name')} | AI参考：确为章节顺序则保留为章节级 |  |  |"
             for i, r in enumerate(chap_prereq, 1)],
        )
    if not rows:
        lines += ["当前无 P1/P2 待裁决项。", ""]
    lines += [
        "## 签收",
        "",
        "| 角色 | 姓名 | 结论（同意全部AI参考/部分调整） | 签字/日期 |",
        "| --- | --- | --- | --- |",
        "| 课程负责教师 |  |  |  |",
        "| 项目负责人 |  |  |  |",
        "",
        "> 未签收前，本清单仅作治理工作底稿，不得写入“图谱 P1/P2 已清零”或“图谱已验收”。",
    ]
    OUT_MD.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"OK: unattached={len(unattached)} bad_belongs={len(bad_belongs)} isolated={len(isolated)} "
          f"dup_cross={len(dup_cross)} chapter_prereq={len(chap_prereq)} total={len(rows)}")
    print("wrote", OUT_MD.relative_to(ROOT))
    print("wrote", OUT_CSV.relative_to(ROOT))


if __name__ == "__main__":
    main()