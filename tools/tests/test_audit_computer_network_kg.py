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
SCRIPT = ROOT / "tools" / "ci" / "audit-computer-network-kg.py"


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
            "course_id": 4007,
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
            "course_id": 4007,
            "parent_id": 0,
            "point_type": "CONCEPT",
            "order_index": 1,
        },
        {
            "id": 2,
            "name": "B",
            "description": "知识点 B",
            "course_id": 4007,
            "parent_id": 1,
            "point_type": "CONCEPT",
            "order_index": 2,
        },
        {
            "id": 3,
            "name": "C",
            "description": "知识点 C",
            "course_id": 4007,
            "parent_id": 3,
            "point_type": "CONCEPT",
            "order_index": 3,
        },
        {
            "id": 4,
            "name": "D",
            "description": "知识点 D",
            "course_id": 4007,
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
            "source_course_id": 4007,
            "target_course_id": 4007,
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
            "target_course_id": 4007,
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
            "source_course_id": 4007,
            "target_course_id": 4007,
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
            "chapter_course_id": 4007,
            "knowledge_point_id": 1,
            "knowledge_point_name": "A",
            "knowledge_point_course_id": 4007,
        }
    ]
    return {
        "status": "audited",
        "metadata": {"port": 3307, "database": "ai_course_platform"},
        "course": {"id": 4007, "name": "计算机网络（A班）"},
        "chapters": chapters,
        "points": points,
        "relations": relations,
        "chapter_point_links": links,
    }


class DatabaseGateTest(unittest.TestCase):
    def test_target_gate_accepts_only_the_fixed_audit_endpoint(self):
        audit.validate_database_target("127.0.0.1", 3307, "ai_course_platform", 4007)
        audit.validate_database_target("localhost", 3307, "ai_course_platform", 4007)
        audit.validate_database_target("::1", 3307, "ai_course_platform", 4007)

        rejected = [
            ("192.168.1.8", 3307, "ai_course_platform", 4007),
            ("127.0.0.1", 3306, "ai_course_platform", 4007),
            ("127.0.0.1", 3307, "other_database", 4007),
            ("127.0.0.1", 3307, "ai_course_platform", 4178),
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

    def test_explicit_chapter_number_does_not_treat_section_as_chapter(self):
        self.assertEqual(audit.explicit_chapter_number("第1章：概述"), 1)
        self.assertEqual(audit.explicit_chapter_number("Chapter 9 无线网络"), 9)
        self.assertEqual(audit.explicit_chapter_number("12章 扩展章"), 12)
        self.assertIsNone(audit.explicit_chapter_number("1.1 计算机网络概述"))
        self.assertNotIn(
            "CHAPTER_ASSOCIATION_WITH_DIRECT_CHAPTER_EDGE",
            audit.STRUCTURAL_REVIEW_CLASSIFICATIONS,
        )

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

    def test_point_evidence_handles_compatibility_characters_that_expand(self):
        chapters = [
            {
                "chapter_number": 1,
                "chapter_title": "概述",
                "absolute_start": 0,
                "sections": [
                    {
                        "section_label": "1.1",
                        "section_title": "网络",
                        "absolute_start": 0,
                        "absolute_end": 40,
                    }
                ],
                "_body": "The ofﬁce network connects hosts.",
            }
        ]
        evidence = audit.point_evidence("office", chapters)
        self.assertEqual(evidence["evidence_status"], "DIRECT_NAME_MATCH")
        self.assertIn("ofﬁce", evidence["snippet"])
        self.assertEqual(evidence["absolute_offset"], 4)

    def test_point_evidence_attribution_separates_alias_title_and_missing(self):
        chapters = [
            {
                "chapter_number": 1,
                "chapter_title": "概述",
                "absolute_start": 0,
                "sections": [
                    {
                        "section_label": "1.1",
                        "section_title": "概述",
                        "absolute_start": 0,
                        "absolute_end": 200,
                    }
                ],
                "_body": "概述\nGPON采用通用封装方法GEM承载多业务。",
            }
        ]
        alias_point = {"name": "GEM(通用封装方法)", "point_type": "CONCEPT"}
        alias_direct = audit.point_evidence(alias_point["name"], chapters)
        alias = audit.point_evidence_attribution(alias_point, alias_direct, chapters)
        self.assertEqual(alias["evidence_attribution"], "ALIAS_SUPPORTED")

        chapter_point = {"name": "第1章 网络概述与体系结构", "point_type": "CHAPTER"}
        chapter_direct = audit.point_evidence(chapter_point["name"], chapters)
        title = audit.point_evidence_attribution(chapter_point, chapter_direct, chapters)
        self.assertEqual(title["evidence_attribution"], "TITLE_DIFFERENCE")

        missing_point = {"name": "完全不存在的人工节点", "point_type": "MODULE"}
        missing_direct = audit.point_evidence(missing_point["name"], chapters)
        missing = audit.point_evidence_attribution(
            missing_point, missing_direct, chapters
        )
        self.assertEqual(missing["evidence_attribution"], "MISSING_EVIDENCE")

    def test_relation_evidence_rejects_templates_and_accepts_narrative(self):
        self.assertFalse(
            audit.relation_evidence_present({"description": "模块主线知识。"})
        )
        self.assertFalse(
            audit.relation_evidence_present(
                {"description": "掌握「分层模型」是学习「以太网」的前提"}
            )
        )
        self.assertTrue(
            audit.relation_evidence_present(
                {"description": "正文说明建立虚电路后才能发送分组。"}
            )
        )

    def test_confirmed_chapter_mapping_overrides_automatic_title_mismatch(self):
        mappings = [
            {
                "textbook_chapter_number": 5,
                "mapping_status": "UNMAPPED",
                "mapping_score": 0.4,
                "platform_chapter_id": None,
                "platform_chapter_title": "",
                "requires_teacher_confirmation": True,
            }
        ]
        platform = [
            {"id": 60, "title": "第6章 传输层"},
        ]
        rows = audit.apply_confirmed_chapter_mapping(mappings, platform)
        self.assertEqual(rows[0]["mapping_status"], "CURRICULUM_CONFIRMED")
        self.assertEqual(rows[0]["platform_chapter_id"], "60")
        self.assertFalse(rows[0]["requires_teacher_confirmation"])
        self.assertEqual(rows[0]["automatic_mapping_status"], "UNMAPPED")

    def test_relation_review_covers_all_semantic_edges(self):
        chapters = [
            {
                "_body": "正文说明A是学习B的基础。",
                "chapter_number": 1,
                "chapter_title": "概述",
            }
        ]
        relations = [
            {
                "id": 1,
                "source_id": 10,
                "target_id": 11,
                "source_name": "A",
                "target_name": "B",
                "relation_type": "PREREQUISITE",
                "description": "正文说明A是学习B的基础。",
                "is_quarantined": False,
            },
            {
                "id": 2,
                "source_id": 10,
                "target_id": 11,
                "source_name": "A",
                "target_name": "B",
                "relation_type": "RELATED",
                "description": "同一主题簇，建议对照学习。",
                "is_quarantined": False,
            },
            {
                "id": 3,
                "source_id": 10,
                "target_id": 12,
                "source_name": "A",
                "target_name": "C",
                "relation_type": "CONTAINS",
                "description": "",
                "is_quarantined": False,
            },
        ]
        rows = audit.build_relation_review_rows(relations, chapters)
        self.assertEqual(len(rows), 2)
        self.assertEqual(
            {row["relation_type"] for row in rows},
            {"PREREQUISITE", "RELATED"},
        )
        self.assertTrue(any(row["semantic_status"] == "DUPLICATE" for row in rows))

    def test_known_high_risk_overrides_match_case_insensitive_names(self):
        cases = [
            ("HTTP 与 DNS", "对称与非对称加密", "UNSUPPORTED"),
            ("移动 IP 与切换机制", "CDN 内容分发原理", "UNSUPPORTED"),
            ("TCP连接", "移动站", "WRONG_DIRECTION"),
            ("服务", "CA", "WRONG_ENDPOINT"),
            ("转发", "AS", "WRONG_ENDPOINT"),
        ]
        relations = [
            {
                "id": index,
                "source_id": 100 + index,
                "target_id": 200 + index,
                "source_name": source_name,
                "target_name": target_name,
                "relation_type": "PREREQUISITE",
                "description": "",
                "is_quarantined": False,
            }
            for index, (source_name, target_name, _) in enumerate(cases, start=1)
        ]
        rows = audit.build_relation_review_rows(
            relations,
            [{"_body": "", "chapter_number": 1, "chapter_title": "概述"}],
        )
        by_pair = {
            (row["source_name"], row["target_name"]): row for row in rows
        }
        for source_name, target_name, expected_status in cases:
            with self.subTest(source_name=source_name, target_name=target_name):
                row = by_pair[(source_name, target_name)]
                self.assertEqual(row["semantic_status"], expected_status)
                self.assertEqual(row["review_priority"], "P0")

    def test_structural_classification_distinguishes_chapter_memberships(self):
        points = [
            {"id": 1, "name": "模块", "parent_id": 0},
            {"id": 10, "name": "第1章", "parent_id": 0},
            {"id": 20, "name": "1.1 节", "parent_id": 0},
            {"id": 30, "name": "第1章：概述", "parent_id": 0},
            {"id": 11, "name": "节点A", "parent_id": 1},
            {"id": 12, "name": "节点B", "parent_id": 10},
            {"id": 13, "name": "节点C", "parent_id": 1},
            {"id": 14, "name": "节点D", "parent_id": 1},
        ]
        relations = [
            {
                "source_id": 11,
                "target_id": 1,
                "relation_type": "CONTAINS_CHAPTER",
                "is_quarantined": False,
            },
            {
                "source_id": 12,
                "target_id": 20,
                "relation_type": "BELONGS_TO",
                "is_quarantined": False,
            },
            {
                "source_id": 13,
                "target_id": 30,
                "relation_type": "BELONGS_TO",
                "is_quarantined": False,
            },
        ]
        links = [
            {
                "knowledge_point_id": 12,
                "chapter_id": 10,
                "chapter_title": "第1章",
            },
            {
                "knowledge_point_id": 13,
                "chapter_id": 10,
                "chapter_title": "第1章 概述",
            },
            {
                "knowledge_point_id": 14,
                "chapter_id": 10,
                "chapter_title": "第1章",
            },
        ]
        rows = audit.build_structure_parent_rows(points, relations, links)
        by_node = {row["node_id"]: row for row in rows}
        self.assertEqual(
            by_node[11]["classification"], "DIRECT_PARENT_AS_CHAPTER_EDGE"
        )
        self.assertEqual(
            by_node[12]["classification"], "FLATTENED_PARENT_WITH_CHAPTER_EDGE"
        )
        self.assertEqual(
            by_node[13]["classification"],
            "CHAPTER_ASSOCIATION_WITH_DIRECT_CHAPTER_EDGE",
        )
        self.assertEqual(by_node[13]["all_belongs_to_parent_ids"], "30")
        self.assertEqual(by_node[13]["linked_chapter_ids"], "10")
        self.assertEqual(by_node[13]["belongs_to_parent_chapter_numbers"], "1")
        self.assertEqual(by_node[13]["linked_chapter_numbers"], "1")
        self.assertEqual(
            by_node[14]["classification"], "CHAPTER_ASSOCIATION_ONLY"
        )
        self.assertNotIn(
            "PARENT_EDGE_MISSING",
            {row["classification"] for row in rows},
        )

    def test_semantic_risks_keep_gate_open(self):
        payload = {
            "issues": [],
            "summary": {
                "semantic_relation_status_counts": {
                    "WRONG_ENDPOINT": 1,
                    "CURRICULUM_SAFE": 5,
                }
            },
        }
        gate = audit.build_gate(payload, "audited")
        self.assertEqual(gate["status"], "TEACHER_SEMANTIC_REVIEW_REQUIRED")
        self.assertFalse(gate["ready_for_formal_import"])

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
            {"id": 10, "course_id": 4007, "parent_id": 0, "title": "第1章 概述", "depth": 0},
            {"id": 20, "course_id": 4007, "parent_id": 0, "title": "第2章 物理层", "depth": 0},
            {"id": 21, "course_id": 4007, "parent_id": 0, "title": "第2章 物理层", "depth": 0},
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

    def test_report_writes_only_priority_semantic_risks_to_teacher_csv(self):
        payload = {
            "generated_at": "test",
            "mode": "test",
            "textbook": {},
            "textbook_chapters": [],
            "standalone_assets": {},
            "database": {},
            "master_rows": [],
            "points_with_depth": [],
            "relations": [],
            "teacher_review_rows": [],
            "structure_parent_rows": [],
            "quarantined_relations": [],
            "issues": [],
            "chapter_mappings": [],
            "relation_review_rows": [
                {
                    "review_priority": "P0",
                    "semantic_status": "UNSUPPORTED",
                    "proposed_action": "QUARANTINE",
                    "source_name": "A",
                    "target_name": "B",
                    "relation_type": "PREREQUISITE",
                    "teacher_decision": "",
                    "teacher_comment": "",
                },
                {
                    "review_priority": "P2",
                    "semantic_status": "CURRICULUM_PLAUSIBLE",
                    "proposed_action": "KEEP",
                    "source_name": "C",
                    "target_name": "D",
                    "relation_type": "RELATED",
                    "teacher_decision": "",
                    "teacher_comment": "",
                },
            ],
            "summary": {
                "semantic_relation_review_count": 2,
                "semantic_relation_risk_count": 1,
            },
        }
        with tempfile.TemporaryDirectory() as temp_dir:
            paths = audit.write_report_bundle(Path(temp_dir), payload)
            risk_path = Path(paths["semantic_risks_csv"])
            with risk_path.open("r", encoding="utf-8-sig", newline="") as handle:
                rows = list(csv.DictReader(handle))
            self.assertEqual(len(rows), 1)
            self.assertEqual(rows[0]["review_priority"], "P0")
            self.assertEqual(rows[0]["source_name"], "A")


if __name__ == "__main__":
    unittest.main()
