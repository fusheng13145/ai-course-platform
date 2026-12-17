# -*- coding: utf-8 -*-
"""D-01：压缩结构基线静态守卫。"""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
BASELINE = ROOT / "backend/src/main/resources/db/baseline/V1__baseline.sql"


def test_schema_baseline_exists_and_is_non_trivial():
    assert BASELINE.exists()
    sql = BASELINE.read_text(encoding="utf-8")
    assert len(sql) > 100_000
    for table in ("users", "courses", "course_chapters", "knowledge_points", "questions"):
        assert f"CREATE TABLE `{table}`" in sql
    assert "flyway_schema_history" not in sql
    assert "DROP TABLE" in sql or "CREATE TABLE" in sql


def test_repo_migrations_remain_intact_for_existing_deployments():
    migration_dir = ROOT / "backend/src/main/resources/db/migration"
    files = sorted(p.name for p in migration_dir.glob("V*.sql"))
    assert "V1__init_schema.sql" in files
    assert any(name.startswith("V83__") for name in files)


