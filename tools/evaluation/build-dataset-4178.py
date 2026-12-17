#!/usr/bin/env python3
"""K-03 数据集生成脚本：把 4178 只读数据包 + 100 题评测集整理为可交付数据集目录。
输出目录：tools/evaluation/datasets/4178/
  entities.csv / relations.csv / chapters.csv / chapter-points.csv
  qa-pairs.jsonl
  README.md / data-dictionary.md / annotation-spec.md / quality-report.md
"""
from __future__ import annotations

import csv
import json
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
PKG = ROOT / "tools" / "evaluation" / "source" / "computer-network-4178"
QA100 = ROOT / "tools" / "evaluation" / "qa-set-4178-100.json"
OUT = ROOT / "tools" / "evaluation" / "datasets" / "4178"
AUDIT = PKG / "quality-report.json"

# 教材《计算机网络》（谢希仁 第8版）9 章标题为知识点相关内容的唯一权威口径
TEXTBOOK_TITLES = {
    7003001: "第1章 概述",
    7003002: "第2章 物理层",
    7003003: "第3章 数据链路层",
    7003004: "第4章 网络层",
    7003005: "4.6 互联网的路由选择协议",
    7003006: "第5章 运输层",
    7003007: "第6章 应用层",
    7003008: "第7章 网络安全",
    7003009: "第8章 互联网上的音频/视频服务",
    7003010: "第9章 无线网络和移动网络",
}


def read(name):
    return json.loads((PKG / name).read_text(encoding="utf-8"))


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    nodes = read("knowledge-points.json")
    rels = read("relations.json")
    cps = read("chapter-points.json")
    chapters = read("chapters.json")
    course = read("course.json")
    node_by_id = {n["id"]: n for n in nodes}
    cp_by_point = {}
    for cp in cps:
        cp_by_point.setdefault(cp["knowledgePointId"], []).append(cp["chapterId"])

    with (OUT / "entities.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(["entity_id", "entity_type", "name", "course_id", "parent_id", "importance",
                    "order_index", "difficulty_level", "estimated_time", "chapter_ids", "description"])
        for n in sorted(nodes, key=lambda x: x["id"]):
            w.writerow([n["id"], n.get("pointType", ""), n.get("name", ""), n.get("courseId", ""),
                        n.get("parentId") if n.get("parentId") is not None else "",
                        n.get("importance", ""), n.get("orderIndex", ""),
                        n.get("difficultyLevel", ""), n.get("estimatedTime", ""),
                        ";".join(map(str, sorted(cp_by_point.get(n["id"], [])))),
                        (n.get("description") or "").replace("\n", " ")])

    with (OUT / "relations.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(["relation_id", "source_id", "source_name", "target_id", "target_name",
                    "relation_type", "strength", "is_quarantined", "description"])
        for r in sorted(rels, key=lambda x: x["id"]):
            s, t = node_by_id.get(r["sourceId"], {}), node_by_id.get(r["targetId"], {})
            w.writerow([r["id"], r["sourceId"], s.get("name", ""), r["targetId"], t.get("name", ""),
                        r.get("relationType", ""), r.get("strength", ""),
                        r.get("isQuarantined", False), (r.get("description") or "").replace("\n", " ")])

    with (OUT / "chapters.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(["chapter_id", "textbook_title", "snapshot_title", "content", "course_id", "duration", "parent_id", "order_index", "is_published"])
        for c in sorted(chapters, key=lambda x: x["id"]):
            w.writerow([c["id"], TEXTBOOK_TITLES.get(c["id"], c.get("title", "")), c.get("title", ""),
                        c.get("content", ""), c.get("courseId", ""),
                        c.get("duration", ""), c.get("parentId") if c.get("parentId") is not None else "",
                        c.get("orderIndex", ""), c.get("isPublished", "")])

    with (OUT / "chapter-points.csv").open("w", encoding="utf-8-sig", newline="") as f:
        w = csv.writer(f)
        w.writerow(["chapter_id", "chapter_title", "knowledge_point_id", "knowledge_point_name"])
        ch_by_id = {c["id"]: TEXTBOOK_TITLES.get(c["id"], c["title"]) for c in chapters}
        for cp in sorted(cps, key=lambda x: (x["chapterId"], x["knowledgePointId"])):
            w.writerow([cp["chapterId"], ch_by_id.get(cp["chapterId"], ""), cp["knowledgePointId"],
                        node_by_id.get(cp["knowledgePointId"], {}).get("name", "")])

    qa = json.loads(QA100.read_text(encoding="utf-8"))
    with (OUT / "qa-pairs.jsonl").open("w", encoding="utf-8", newline="\n") as f:
        for q in qa["questions"]:
            rec = {
                "qa_id": q["id"], "course_id": 4178, "question": q["question"],
                "reference_answer": q["reference_answer"], "keywords": q["keywords"],
                "chapter": q["chapter"], "domain": q.get("domain", ""), "difficulty": q["difficulty"],
                "source": q.get("source", ""), "origin": q.get("origin", ""),
                "human_reviewed": bool(q.get("human_reviewed", False)),
            }
            f.write(json.dumps(rec, ensure_ascii=False) + "\n")

    # 统计
    type_counts = Counter(n.get("pointType", "") for n in nodes)
    rel_counts = Counter(r.get("relationType", "") for r in rels)
    audit = json.loads(AUDIT.read_text(encoding="utf-8"))
    qa_origin = Counter(q.get("origin") for q in qa["questions"])

    readme = f"""# 《计算机网络》4178 数据集（K-03）

> 生成时间：2026-12-17｜生成脚本：`tools/evaluation/build-dataset-4178.py`
> 数据源：`tools/evaluation/source/computer-network-4178/`（生产库导出快照）+ `tools/evaluation/qa-set-4178-100.json`

| 文件 | 行数 | 说明 |
| --- | ---: | --- |
| `entities.csv` | {len(nodes)} | 知识点实体（chapter_ids 为章节挂接汇总） |
| `relations.csv` | {len(rels)} | 实体关系（含类型、强度、描述） |
| `chapters.csv` | {len(chapters)} | 平台章节（textbook_title 按教材 9 章权威标题；snapshot_title 为快照原值） |
| `chapter-points.csv` | {len(cps)} | 章节—知识点挂接 |
| `qa-pairs.jsonl` | {len(qa['questions'])} | 问答评测对（{qa_origin.get('existing', 0)} 题既有 + {qa_origin.get('ai_draft', 0)} 题 AI 起草，全部 `human_reviewed=false`） |
| `data-dictionary.md` | — | 字段口径与数据字典 |
| `annotation-spec.md` | — | 标注规范 |
| `quality-report.md` | — | 数据质量摘要（引用 `tools/evaluation/source/computer-network-4178/quality-report.md`） |

实体类型：{dict(sorted(type_counts.items()))}
关系类型：{dict(sorted(rel_counts.items()))}
课程：{course['id']} {course['name']}（{course['code']}，{course.get('semester','')}）

**使用边界**：`qa-pairs.jsonl` 中 {qa_origin.get('ai_draft', 0)} 题为 AI 起草、尚未经真人审题；整份数据集未经教师签收与正式发布，仅作 K-03 工作底稿与内部评测使用，不得称为“已验收数据集”。
"""
    (OUT / "README.md").write_text(readme, encoding="utf-8")

    dictionary = """# 数据字典 · 4178 数据集

## entities.csv
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| entity_id | int | 知识点 ID，唯一主键 |
| entity_type | str | CHAPTER/MODULE/CONCEPT/PRINCIPLE/SKILL |
| name | str | 知识点名称 |
| course_id | int | 所属课程 ID（4178） |
| parent_id | int/null | 父节点 ID（层级结构） |
| importance | int | 重要度（1–10） |
| order_index | int | 排序序号 |
| difficulty_level | str/null | 难度等级 |
| estimated_time | int | 预计学习时长（分钟） |
| chapter_ids | str | 挂接章节 ID，多个用 `;` 分隔 |
| description | str | 知识点描述 |

## relations.csv
| 字段 | 类型 | 说明 |
| --- | --- | --- |
| relation_id | int | 关系 ID，唯一主键 |
| source_id / target_id | int | 源/目标知识点 ID |
| source_name / target_name | str | 冗余名称，便于阅读 |
| relation_type | str | PREREQUISITE（先修）/ RELATED（相关）/ CONTAINS / BELONGS_TO 等 |
| strength | float | 关系强度 0–1（缺失时为默认值） |
| is_quarantined | bool | 是否被隔离（不参与推理） |
| description | str | 关系证据/说明 |

## chapters.csv / chapter-points.csv
- `chapters.csv`：章节主表（chapter_id、title、parent_id、order_index、duration、is_published 等）。
- `chapter-points.csv`：章节与知识点多对多挂接（chapter_id、knowledge_point_id 及冗余名称）。

## qa-pairs.jsonl
每行一个 JSON 对象：
| 字段 | 说明 |
| --- | --- |
| qa_id | 题号 CN-001…CN-100 |
| question / reference_answer | 题干与参考答案 |
| keywords | 判分关键词列表 |
| chapter / domain / difficulty | 章节归属、领域、难度（easy/medium/hard） |
| source | 题目出处说明 |
| origin | existing（既有题）或 ai_draft（AI 起草） |
| human_reviewed | 是否经真人审题复核（当前全部 false） |
"""
    (OUT / "data-dictionary.md").write_text(dictionary, encoding="utf-8")

    spec = """# 标注规范 · 4178 数据集

## 1. 知识图谱标注（R-K1）
- 判定对象：59 个知识点 + 55 条关系 = 114 条。
- 判定标签：✓ 正确 / △ 部分 / ✗ 错误；关系额外核对类型（PREREQUISITE/RELATED/SAME 等）是否正确。
- 判定人：3 人独立填写，取多数票；1 人标 ✗ 即转复核，复核结论单列。
- AI 预填与建议只能作为参考，**不得抄入 A/B/C 栏**。

## 2. 问答评测标注（R-K2）
- 题目来源：`tools/evaluation/qa-set-4178-100.json`（CN-001~CN-010 既有；CN-011~CN-100 为 AI 起草）。
- 流程：真人先审题（确认参考答案无事实错误、题干清晰），再审定实际系统回答。
- 判定标签：✓ 正确（覆盖要点且无事实错误）/ △ 部分正确 / ✗ 错误（含编造、拒答错误）。
- 3 人独立判定，多数票为最终结果；准确率 = 多数票 ✓ 题数 / 100，达标线 ≥90%。

## 3. 满意度问卷（R-K3）
- 对象：≥30 名真实使用过课程 4178 的学生，匿名编号 S01…。
- 10 题 5 级量表 + 1 道必填开放题；全选同一档的问卷判为无效。
- 满意度 =（4 分 + 5 分人数）/ 有效样本；总体满意度取 Q1–Q3；达标线 ≥85%。

## 4. 数据脱敏与合规
- 数据集不含教师/学生身份、账号、选课与成绩、AI 对话记录（与 manifest.privacy 一致）。
- 不得把 AI 预判/预标注冒充真人标注；不得用自动判分替代人工判定。
"""
    (OUT / "annotation-spec.md").write_text(spec, encoding="utf-8")

    issues = {i["code"]: i["count"] for i in audit.get("issues", [])}
    qr = f"""# 数据质量摘要 · 4178 数据集

> 引用来源：`tools/evaluation/source/computer-network-4178/quality-report.json`（生成于 {audit.get('generated_at')}）
> 本文件只是摘要，完整报告以 `tools/evaluation/source/computer-network-4178/quality-report.md` 为准。

| 项 | 数值 |
| --- | ---: |
| 节点 | {audit['counts']['nodes']} |
| 关系 | {audit['counts']['relations']} |
| 章节—知识点挂接 | {audit['counts']['chapter_points']} |
| 章节 | {audit['counts']['chapters']} |
| 叶子知识点 | {audit['counts']['leaf_nodes']} |
| 未挂接叶子知识点 | {issues.get('NODE_UNATTACHED', 0)} |
| BELONGS_TO 目标非章节/模块 | {issues.get('BELONGS_TO_NON_CHAPTER', 0)} |
| 语义孤立叶子知识点 | {issues.get('NODE_SEMANTIC_ISOLATED', 0)} |
| 跨类型同名 | {issues.get('NAME_DUPLICATE_CROSS_TYPE', 0)} |
| 章节级先修边 | {issues.get('CHAPTER_LEVEL_PREREQ', 0)} |
| P0 / P1 / P2 类型数 | {audit['summary']['P0']} / {audit['summary']['P1']} / {audit['summary']['P2']} |
| 门禁 | {audit['summary']['gate']} |

问答集：100 题（既有 {qa_origin.get('existing', 0)} + AI 起草 {qa_origin.get('ai_draft', 0)}），human_reviewed=true 为 0 题。

**结论边界**：P0=0 只说明可安全导入；P1/P2 逐条裁决见 `docs/operations/active/kg-adjudication-4178.md`（待教师签收）。数据集尚未经教师签收，不得宣称“已验收/已达标”。
"""
    (OUT / "quality-report.md").write_text(qr, encoding="utf-8")
    print(f"OK dataset: entities={len(nodes)} relations={len(rels)} chapters={len(chapters)} "
          f"chapter_points={len(cps)} qa={len(qa['questions'])}")


if __name__ == "__main__":
    main()