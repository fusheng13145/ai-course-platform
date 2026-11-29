# -*- coding: utf-8 -*-
"""《计算机网络》知识图谱只读盘点的本地门禁测试。"""

from __future__ import annotations

import csv
import importlib.util
import sys
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch


ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts" / "audit-computer-network-kg.py"


def _load_module():
    spec = importlib.util.spec_from_file_location("audit_computer_network_kg", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


audit = _load_module()


def _database_fixture():
    chapters = [
        {
            "id": 10,
            "course_id": 4178,
            "parent_id": 0,
            "title": "第1章 概述",
            "order_index": 1,
            "is_published": True,
        }
    ]
    points = [
        {
            "id": 1,
            "name": "A",
            "description": "知识点 A",
            "course_id": 4178,
            "parent_id": 0,
            "point_type": "CONCEPT",
            "order_index": 1,
        },
        {
            "id": 2,
            "name": "B",
            "description": "知识点 B",
            "course_id": 4178,
            "parent_id": 1,
            "point_type": "CONCEPT",
            "order_index": 2,
        },
        {
            "id": 3,
            "name": "C",
            "description": "知识点 C",
            "course_id": 4178,
            "parent_id": 3,
            "point_type": "CONCEPT",
            "order_index": 3,
        },
        {
            "id": 4,
            "name": "D",
            "description": "知识点 D",
            "course_id": 4178,
            "parent_id": 999,
            "point_type": "CONCEPT",
            "order_index": 4,
        },
    ]
    relations = [
        {
            "id": 100,
            "source_id": 1,
            "target_id": 2,
            "source_name": "A",
            "target_name": "B",
            "source_course_id": 4178,
            "target_course_id": 4178,
            "relation_type": "PREREQUISITE",
            "raw_relation_type": "依赖",
            "is_quarantined": False,
            "description": "",
        },
        {
            "id": 101,
            "source_id": 1,
            "target_id": 2,
            "source_name": "A",
            "target_name": "B",
            "source_course_id": 1,
            "target_course_id": 4178,
            "relation_type": "RELATED",
            "raw_relation_type": "关联",
            "is_quarantined": False,
            "description": "跨课程样例",
        },
        {
            "id": 102,
            "source_id": 1,
            "target_id": 2,
            "source_name": "A",
            "target_name": "B",
            "source_course_id": 4178,
            "target_course_id": 4178,
            "relation_type": "RELATED",
            "raw_relation_type": "包含",
            "is_quarantined": True,
            "description": "隔离边样例",
        },
    ]
    links = [
        {
            "id": 200,
            "chapter_id": 10,
            "chapter_title": "第1章 概述",
            "chapter_course_id": 4178,
            "knowledge_point_id": 1,
            "knowledge_point_name": "A",
            "knowledge_point_course_id": 4178,
        }
    ]
    return {
        "status": "audited",
        "metadata": {"port": 3307, "database": "ai_course_platform"},
        "course": {"id": 4178, "name": "计算机网络"},
        "chapters": chapters,
        "points": points,
        "relations": relations,
        "chapter_point_links": links,
    }


class DatabaseGateTest(unittest.TestCase):
    def test_target_gate_accepts_only_the_fixed_audit_endpoint(self):
        audit.validate_database_target("127.0.0.1", 3307, "ai_course_platform", 4178)
        audit.validate_database_target("localhost", 3307, "ai_course_platform", 4178)
        audit.validate_database_target("::1", 3307, "ai_course_platform", 4178)

        rejected = [
            ("192.168.1.8", 3307, "ai_course_platform", 4178),
            ("127.0.0.1", 3306, "ai_course_platform", 4178),
            ("127.0.0.1", 3307, "other_database", 4178),
            ("127.0.0.1", 3307, "ai_course_platform", 1),
        ]
        for target in rejected:
            with self.subTest(target=target), self.assertRaises(audit.AuditError):
                audit.validate_database_target(*target)

    def test_read_only_client_rejects_non_3307_target_at_construction(self):
        with self.assertRaisesRegex(audit.AuditError, "3307"):
            audit.ReadOnlyMySql(
                mysql="mysql",
                host="127.0.0.1",
                port=3306,
                user="reader",
                database="ai_course_platform",
                password="not-used",
            )

    def test_sql_gate_allows_one_select_and_rejects_writes_or_multiple_statements(self):
        self.assertEqual(audit.ReadOnlyMySql._validate_sql("SELECT 1;"), "SELECT 1")
        statements = [
            "INSERT INTO courses VALUES (1)",
            "UPDATE courses SET name='x'",
            "DELETE FROM courses",
            "ALTER TABLE courses ADD COLUMN x INT",
            "SELECT 1; DROP TABLE courses",
        ]
        for statement in statements:
            with self.subTest(statement=statement), self.assertRaises(audit.AuditError):
                audit.ReadOnlyMySql._validate_sql(statement)

    def test_password_is_in_subprocess_environment_and_redacted_from_errors(self):
        secret = "unit-test-secret"
        calls = []

        def fake_run(command, **kwargs):
            calls.append((command, kwargs))
            return SimpleNamespace(returncode=1, stdout="", stderr=f"denied {secret}")

        client = audit.ReadOnlyMySql(
            mysql="mysql",
            host="127.0.0.1",
            port=3307,
            user="reader",
            database="ai_course_platform",
            password=secret,
        )
        with patch.object(audit.subprocess, "run", side_effect=fake_run):
            with self.assertRaises(audit.AuditError) as raised:
                client.query("SELECT 1")

        self.assertNotIn(secret, str(raised.exception))
        command, kwargs = calls[0]
        self.assertNotIn(secret, command)
        self.assertEqual(kwargs["env"]["MYSQL_PWD"], secret)


class TextbookAndHierarchyTest(unittest.TestCase):
    def test_chapter_numbers_support_arabic_and_chinese_labels(self):
        self.assertEqual(audit.chapter_number("第 4 章 网络层"), 4)
        self.assertEqual(audit.chapter_number("第九章 无线网络"), 9)
        self.assertEqual(audit.chapter_number("12章 扩展章"), 12)
        self.assertIsNone(audit.chapter_number("概 述"))

    def test_section_parser_prefers_numeric_headings_and_ignores_units(self):
        body = "\n".join(
            [
                "1.1 计算机网络在信息时代中的作用",
                "正文",
                "1.2 互联网概述",
                "2.4 GHz",
                "2.5 Gbit/s",
                "扫一扫",
            ]
        )
        headings = audit.find_section_headings(body, 1)
        self.assertEqual(
            [(row["section_label"], row["section_title"]) for row in headings],
            [
                ("1.1", "计算机网络在信息时代中的作用"),
                ("1.2", "互联网概述"),
            ],
        )

    def test_section_parser_keeps_ipv6_and_cleans_heading_text(self):
        body = "\n".join(
            [
                "4.4 网际控制报文协议 ICMP",
                "4.5 IPv6",
                "5.8 TCP的拥塞控制                                  扫一扫",
                "9.3 蜂 窝 移 动 通 信 网",
            ]
        )
        headings = audit.find_section_headings(body, 4)
        self.assertEqual(
            [(row["section_label"], row["section_title"]) for row in headings],
            [
                ("4.4", "网际控制报文协议 ICMP"),
                ("4.5", "IPv6"),
            ],
        )
        self.assertEqual(
            audit.find_section_headings(body, 5)[0]["section_title"],
            "TCP的拥塞控制",
        )
        self.assertEqual(
            audit.find_section_headings(body, 9)[0]["section_title"],
            "蜂窝移动通信网",
        )

    def test_hierarchy_reports_cycle_missing_parent_and_cross_course_relation(self):
        textbook_chapters = [
            {
                "chapter_label": "第1章",
                "chapter_number": 1,
                "chapter_title": "概述",
                "absolute_start": 0,
                "absolute_end": 20,
                "body_chars": 20,
                "section_count": 1,
                "sections": [
                    {
                        "section_label": "1.1",
                        "section_title": "概述",
                        "absolute_start": 0,
                        "absolute_end": 20,
                        "body_chars": 20,
                    }
                ],
                "_body": "1.1 概述\nA 依赖 B",
            }
        ]
        payload = audit.build_analysis(
            {"chapter_count": 1},
            textbook_chapters,
            {"missing_section_graph_chapters": []},
            _database_fixture(),
        )

        self.assertEqual(payload["summary"]["relation_total"], 3)
        self.assertEqual(payload["summary"]["relation_quarantined"], 1)
        self.assertEqual(payload["summary"]["relation_cross_course"], 1)
        issue_codes = {item["code"]: item["count"] for item in payload["issues"]}
        self.assertGreaterEqual(issue_codes["POINT_HIERARCHY_ANOMALY"], 2)
        self.assertEqual(issue_codes["CROSS_COURSE_RELATIONS"], 1)
        self.assertTrue(
            any(
                row["review_category"] == "QUARANTINED_RELATION"
                for row in payload["teacher_review_rows"]
            )
        )

    def test_chapter_mapping_keeps_exact_and_ambiguous_statuses_visible(self):
        textbook = [
            {
                "chapter_label": "第1章",
                "chapter_number": 1,
                "chapter_title": "概述",
                "body_chars": 100,
                "section_count": 2,
            },
            {
                "chapter_label": "第2章",
                "chapter_number": 2,
                "chapter_title": "物理层",
                "body_chars": 100,
                "section_count": 2,
            },
        ]
        platform = [
            {"id": 10, "course_id": 4178, "parent_id": 0, "title": "第1章 概述", "depth": 0},
            {"id": 20, "course_id": 4178, "parent_id": 0, "title": "第2章 物理层", "depth": 0},
            {"id": 21, "course_id": 4178, "parent_id": 0, "title": "第2章 物理层", "depth": 0},
        ]
        mappings, selected = audit.build_chapter_mapping(textbook, platform)
        self.assertEqual(mappings[0]["mapping_status"], "EXACT_TITLE")
        self.assertEqual(mappings[1]["mapping_status"], "AMBIGUOUS")
        self.assertIn(1, selected)
        self.assertIsNone(selected[2])
        self.assertTrue(mappings[1]["requires_teacher_confirmation"])


class ReportTest(unittest.TestCase):
    def test_csv_output_has_utf8_bom_and_teacher_columns(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            path = Path(temp_dir) / "teacher-review.csv"
            audit.write_csv(
                path,
                [
                    {
                        "review_category": "POINT_EVIDENCE",
                        "target_id": 1,
                        "title_or_endpoint": "MAC",
                        "detail": "正文未直接命中",
                        "source": "authoritative-docx",
                        "teacher_decision": "",
                        "teacher_comment": "",
                    }
                ],
                ["review_category", "target_id", "teacher_decision", "teacher_comment"],
            )
            raw = path.read_bytes()
            self.assertTrue(raw.startswith(b"\xef\xbb\xbf"))
            with path.open("r", encoding="utf-8-sig", newline="") as handle:
                rows = list(csv.DictReader(handle))
            self.assertEqual(rows[0]["title_or_endpoint"], "MAC")
            self.assertIn("teacher_decision", rows[0])
            self.assertIn("teacher_comment", rows[0])


if __name__ == "__main__":
    unittest.main()
