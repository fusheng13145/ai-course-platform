# -*- coding: utf-8 -*-
"""X-01 候选隔离包校验测试（不写生产图）。"""
from __future__ import annotations

import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

from tools.course import graph_candidates as gc


SOURCE = ROOT / "tools" / "evaluation" / "source" / "computer-network-4178"
TEXT = ("数据链路层在相邻节点之间提供成帧、差错控制与流量控制。"
        "差错检测以 CRC 循环冗余校验为代表。CSMA/CD 的核心思想是先听后发、边发边听。")


def _build(tmp_path, text=TEXT, chapter_id=7003003):
    text_file = tmp_path / "frozen.txt"
    text_file.write_text(text, encoding="utf-8")
    return gc.build_shadow_batch(SOURCE, chapter_id, text_file)


def test_build_shadow_batch_has_full_evidence_and_is_pending(tmp_path):
    batch = _build(tmp_path)
    report = gc.validate_batch(batch, TEXT)
    assert report["pass"] is True, report["errors"]
    assert report["stats"]["candidates"] == 35  # 第 3 章 11 点 + 24 关系
    assert report["stats"]["evidenceCoverage"] == 1.0
    assert report["stats"]["byStatus"]["PENDING"] == 35
    # 产物不含生产审核状态：全部候选都必须由教师后续审核
    assert all(c["reviewStatus"] == "PENDING" for c in batch["candidates"])


def test_validate_rejects_missing_or_forged_evidence(tmp_path):
    batch = _build(tmp_path)
    batch["candidates"][0]["sourceRefs"] = []
    batch["candidates"][1]["sourceRefs"][0]["quote"] = "教材中不存在的原文片段"
    report = gc.validate_batch(batch, TEXT)
    assert report["pass"] is False
    assert any("缺少 sourceRefs" in e for e in report["errors"])
    assert any("未在冻结原文命中" in e for e in report["errors"])


def test_validate_detects_duplicate_key_and_dedup_groups(tmp_path):
    batch = _build(tmp_path)
    batch["candidates"][1]["candidateKey"] = batch["candidates"][0]["candidateKey"]
    batch["candidates"][1]["dedupKey"] = batch["candidates"][0]["dedupKey"]
    report = gc.validate_batch(batch, TEXT)
    assert report["pass"] is False
    assert any("candidateKey 重复" in e for e in report["errors"])
    assert report["stats"]["duplicateGroups"] >= 1


def test_validate_approved_requires_reviewer_metadata(tmp_path):
    batch = _build(tmp_path)
    batch["candidates"][0]["reviewStatus"] = "APPROVED"
    report = gc.validate_batch(batch, TEXT)
    assert report["pass"] is False
    assert any("APPROVED 必须带 reviewedBy/reviewedAt" in e for e in report["errors"])


def test_batch_key_is_stable_for_same_input(tmp_path):
    b1 = _build(tmp_path)
    b2 = _build(tmp_path)
    assert b1["inputManifest"]["frozenTextSha256"] == b2["inputManifest"]["frozenTextSha256"]
    assert b1["batchKey"] == b2["batchKey"]
    assert b1["inputManifest"]["sourceFiles"]["knowledge-points.json"] == \
        b2["inputManifest"]["sourceFiles"]["knowledge-points.json"]


def test_evaluate_against_source_reports_full_baseline_match(tmp_path):
    batch = _build(tmp_path)
    metrics = gc.evaluate_against_source(batch, SOURCE, 7003003)
    assert metrics["points"]["matched"] == 11
    assert metrics["points"]["precision"] == 1.0
    assert metrics["points"]["recall"] == 1.0
    assert metrics["relations"]["matched"] == 24
    assert metrics["relations"]["precision"] == 1.0
    assert metrics["relations"]["recall"] == 1.0
    assert metrics["points"]["missingIds"] == []


def test_evaluate_against_source_detects_missing_and_unexpected(tmp_path):
    batch = _build(tmp_path)
    removed = next(c for c in batch["candidates"] if c["entityType"] == "POINT")
    batch["candidates"].remove(removed)
    batch["candidates"][0]["payload"]["id"] = 99999999
    metrics = gc.evaluate_against_source(batch, SOURCE, 7003003)
    assert metrics["points"]["recall"] < 1.0
    assert removed["payload"]["id"] in metrics["points"]["missingIds"]
    assert 99999999 in metrics["points"]["unexpectedIds"]
    assert metrics["points"]["precision"] < 1.0


def test_cli_report_round_trip(tmp_path, capsys):
    text_file = tmp_path / "frozen.txt"
    text_file.write_text(TEXT, encoding="utf-8")
    batch_file = tmp_path / "batch.json"
    report_file = tmp_path / "report.json"
    batch_file.write_text(json.dumps(_build(tmp_path), ensure_ascii=False), encoding="utf-8")
    rc = gc.main(["report", "--batch", str(batch_file), "--text-file", str(text_file),
                  "--chapter-id", "7003003", "--out", str(report_file)])
    out = json.loads(capsys.readouterr().out)
    assert rc == 0
    assert out["quality"]["points"]["recall"] == 1.0
    assert report_file.is_file()


def test_cli_validate_round_trip(tmp_path, capsys):
    text_file = tmp_path / "frozen.txt"
    text_file.write_text(TEXT, encoding="utf-8")
    out = tmp_path / "batch.json"
    rc = gc.main(["build", "--source-dir", str(SOURCE), "--chapter-id", "7003003",
                  "--text-file", str(text_file), "--out", str(out)])
    assert rc == 0
    data = json.loads(out.read_text(encoding="utf-8"))
    assert data["contractVersion"] == "x01-shadow-v1"
    rc = gc.main(["validate", "--batch", str(out), "--text-file", str(text_file)])
    assert rc == 0
    assert '"pass": true' in capsys.readouterr().out