# -*- coding: utf-8 -*-
"""Guard tests for tools/db/legacy/seed-network-demo.py and its bundled SQL."""
from __future__ import annotations

import importlib.util
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MODULE_PATH = ROOT / "tools" / "db" / "legacy" / "seed-network-demo.py"
SEED_SQL = ROOT / "tools" / "db" / "legacy" / "seed-network-demo-20261210.sql"
CLEANUP_SQL = ROOT / "tools" / "db" / "legacy" / "cleanup-non-network-20261210.sql"


def _load_module():
    spec = importlib.util.spec_from_file_location("seed_network_demo", MODULE_PATH)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


seed = _load_module()


def test_split_sql_keeps_semicolons_inside_strings():
    sql = "SELECT 'a;b'; -- comment ;\nSELECT 2; /* block ; */ SELECT 3;"
    assert seed.split_sql(sql) == ["SELECT 'a;b'", "SELECT 2", "SELECT 3"]


def test_insert_is_made_idempotent_without_touching_other_statements():
    assert seed.make_idempotent("INSERT INTO t (id) VALUES (1)").startswith("INSERT IGNORE INTO")
    assert seed.make_idempotent("UPDATE t SET id=1") == "UPDATE t SET id=1"


def test_bundled_sql_files_exist_and_are_scoped_to_4178():
    assert SEED_SQL.is_file()
    assert CLEANUP_SQL.is_file()
    seed_text = SEED_SQL.read_text(encoding="utf-8")
    assert "INSERT INTO discussion_reports" in seed_text
    assert "UPDATE discussion_topics SET chapter_id=7203011" in seed_text
    assert "UPDATE sign_in_records SET status='SIGNED'" in seed_text
    assert "UPDATE course_chapters SET parent_id=7003004, order_index=3" in seed_text


def test_control_statements_are_skipped_by_runner():
    assert seed.is_control("SET FOREIGN_KEY_CHECKS=0")
    assert seed.is_control("START TRANSACTION")
    assert seed.is_control("COMMIT")
    assert not seed.is_control("UPDATE courses SET name='x'")
