# -*- coding: utf-8 -*-
"""教材接入 v2 的本地安全门禁测试。

测试只构造临时教材，不访问网络、不连接数据库。
"""
from __future__ import annotations

import importlib.util
import sys
import tempfile
import unittest
import zipfile
from datetime import datetime, timezone
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "tools" / "db" / "ingest-textbook-deepgraph.py"


def _load_module():
    spec = importlib.util.spec_from_file_location("ingest_textbook_deepgraph", SCRIPT)
    module = importlib.util.module_from_spec(spec)
    assert spec.loader is not None
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


ingest = _load_module()


def _write_ooxml(path: Path, paragraphs) -> None:
    namespaces = (
        'xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"'
    )
    body = "".join(
        f"<w:p><w:r><w:t>{text}</w:t></w:r></w:p>"
        for text in paragraphs
    )
    document = (
        f'<?xml version="1.0" encoding="UTF-8"?>'
        f"<w:document {namespaces}><w:body>{body}</w:body></w:document>"
    )
    content_types = (
        '<?xml version="1.0" encoding="UTF-8"?>'
        '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">'
        '<Default Extension="xml" ContentType="application/xml"/>'
        "</Types>"
    )
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("[Content_Types].xml", content_types)
        archive.writestr("word/document.xml", document)


class TextbookInspectionTest(unittest.TestCase):
    def test_rejects_plain_text_disguised_as_docx(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            path = Path(temp_dir) / "伪教材.docx"
            path.write_text(
                "第1章 概述\n正文\n第2章 物理层\n正文\n",
                encoding="utf-8",
            )
            inventory = ingest.inspect_textbook(path)
            self.assertEqual(inventory["content_kind"], "plain_text")
            self.assertFalse(inventory["extension_matches_content"])
            with self.assertRaisesRegex(ValueError, "真实 OOXML DOCX"):
                ingest.validate_inventory(inventory, expected_chapters=2)

    def test_reads_real_ooxml_and_finds_chapters(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            path = Path(temp_dir) / "教材.docx"
            _write_ooxml(
                path,
                [
                    "第 1 章 概述",
                    "这是第一章的正文。" * 4,
                    "第 2 章 物理层",
                    "这是第二章的正文。" * 4,
                ],
            )
            inventory = ingest.inspect_textbook(path)
            ingest.validate_inventory(inventory, expected_chapters=2)
            self.assertEqual(inventory["content_kind"], "ooxml_docx")
            self.assertEqual(inventory["chapter_count"], 2)
            self.assertEqual(
                [item["label"] for item in inventory["chapters"]],
                ["第1章", "第2章"],
            )
            self.assertEqual(inventory["chapters"][0]["titles"], ["概述"])

    def test_spaced_headings_reach_nine_chapters_and_ignore_toc_titles(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            path = Path(temp_dir) / "教材.docx"
            paragraphs = [
                f"第 {index} 章 目录标题 {index}页"
                for index in range(1, 10)
            ]
            for index in range(1, 10):
                paragraphs.extend(
                    [
                        f"第 {index} 章 正文标题{index}",
                        f"第{index}章正文内容。" * 5,
                    ]
                )
            _write_ooxml(path, paragraphs)
            inventory = ingest.inspect_textbook(path)
            ingest.validate_inventory(inventory, expected_chapters=9)
            self.assertEqual(inventory["chapter_count"], 9)
            self.assertEqual(
                [item["selected_title"] for item in inventory["chapters"]],
                [f"正文标题{index}" for index in range(1, 10)],
            )

    def test_chapter_gate_reports_missing_chapters(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            path = Path(temp_dir) / "教材.docx"
            _write_ooxml(
                path,
                [
                    "第1章 概述",
                    "正文" * 20,
                    "第2章 物理层",
                    "正文" * 20,
                ],
            )
            inventory = ingest.inspect_textbook(path)
            with self.assertRaisesRegex(ValueError, "期望 9 章，实际识别 2 章"):
                ingest.validate_inventory(inventory, expected_chapters=9)

    def test_reads_docx_member_directly_from_zip(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            docx_path = Path(temp_dir) / "教材.docx"
            _write_ooxml(
                docx_path,
                ["第 1 章 概述", "正文" * 20, "第 2 章 物理层", "正文" * 20],
            )
            archive_path = Path(temp_dir) / "source.zip"
            member = "course/data/计算机网络.docx"
            with zipfile.ZipFile(archive_path, "w") as archive:
                archive.write(docx_path, member)

            inventory = ingest.inspect_textbook_zip_member(archive_path, member)
            ingest.validate_inventory(inventory, expected_chapters=2)
            self.assertEqual(inventory["file_name"], "计算机网络.docx")
            self.assertEqual(inventory["source_member"], member)
            self.assertEqual(inventory["content_kind"], "ooxml_docx")


class SafetyGateTest(unittest.TestCase):
    def test_batch_id_is_derived_from_utc_time_hash_and_course(self):
        batch_id = ingest.make_batch_id(
            course_id=4178,
            textbook_sha256="abcdef1234567890",
            now=datetime(2026, 11, 29, 8, 30, tzinfo=timezone.utc),
        )
        self.assertEqual(batch_id, "kg-cn-4178-20261129T083000Z-abcdef123456")
        self.assertEqual(ingest.validate_batch_id(batch_id), batch_id)

    def test_batch_id_rejects_path_like_input(self):
        with self.assertRaises(ValueError):
            ingest.validate_batch_id("../../prod")

    def test_loopback_target_gate(self):
        self.assertTrue(ingest.target_is_loopback("http://127.0.0.1:8600"))
        self.assertTrue(ingest.target_is_loopback("http://localhost:8600"))
        self.assertFalse(ingest.target_is_loopback("https://course.example.edu"))


if __name__ == "__main__":
    unittest.main()
