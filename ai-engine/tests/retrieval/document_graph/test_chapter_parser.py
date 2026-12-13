"""章标题解析的离线回归测试（无网络、无数据库、无第三方依赖）。"""

from __future__ import annotations

import unittest

from aicourse_ai.capabilities.retrieval.document_graph.pipeline.chaptering import CHAPTER_RE, split_textbook_chapters


class ChapterParserTest(unittest.TestCase):
    def test_accepts_spaces_between_chapter_markers(self):
        text = "第 1 章 概述\n" + "正文" * 20 + "\n第2章 物理层\n" + "正文" * 20
        self.assertEqual(len(list(CHAPTER_RE.finditer(text))), 2)
        chapters = split_textbook_chapters(text)
        self.assertEqual(
            list(chapters),
            ["第1章 概述", "第2章 物理层"],
        )

    def test_prefers_body_heading_over_toc_heading(self):
        text = "\n".join(
            [
                "第 1 章 概述 1",
                "第 2 章 物理层 8",
                "第 1 章 概述",
                "第一章正文" * 20,
                "第 2 章 物理层",
                "第二章正文" * 20,
            ]
        )
        chapters = split_textbook_chapters(text)
        self.assertEqual(
            list(chapters),
            ["第1章 概述", "第2章 物理层"],
        )
        self.assertNotIn("1", list(chapters)[0].split()[-1])

    def test_body_sentence_starting_with_chapter_label_is_not_a_heading(self):
        text = "\n".join(
            [
                "第 1 章 概述",
                "第1章正文从这一句开始，它不是标题。",
                "第 2 章 物理层",
                "第二章正文" * 20,
            ]
        )
        chapters = split_textbook_chapters(text)
        self.assertEqual(list(chapters), ["第1章 概述", "第2章 物理层"])

    def test_falls_back_to_full_text_without_chapter(self):
        self.assertEqual(split_textbook_chapters("一段普通正文。"), {"全文": "一段普通正文。"})


if __name__ == "__main__":
    unittest.main()
