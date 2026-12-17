-- K-05：教材 9 章主表种子数据（由 tools/db/k05-textbook/generate.py 从 rag_corpus_4178_textbook.json 生成）
-- 幂等：按主键/唯一键 ON DUPLICATE KEY UPDATE。执行前请先执行 01_create_textbook_main.sql。
-- 权威教材：计算机网络第八版谢希仁-第八版（1）.docx
-- 教材 DOCX SHA-256：3c2d3a54f13e0534de99798da9f669e34b0db028749fbf2226e413becd01a90e
-- 语料生成时间：2026-12-09T10:29:50+00:00；清洗后总字符：514073

INSERT INTO textbook_chapters
    (id, course_id, chapter_no, title, document_name, content_chars, raw_chars,
     exercises_trimmed, platform_chapter_id, source_file, source_sha256, content_sha256)
VALUES
  (417801, 4178, 1, '第1章 概述', '计算机网络（第8版）第1章 概述', 45443, 53171, 1, 7003001, '计算机网络第八版谢希仁-第八版（1）.docx', '3c2d3a54f13e0534de99798da9f669e34b0db028749fbf2226e413becd01a90e', '9bb2b0b2bfacda80c2b19a86e6bfce765f5e1090c3634c8dedfa56d2a071addd'),
  (417802, 4178, 2, '第2章 物理层', '计算机网络（第8版）第2章 物理层', 33997, 38664, 1, 7003002, '计算机网络第八版谢希仁-第八版（1）.docx', '3c2d3a54f13e0534de99798da9f669e34b0db028749fbf2226e413becd01a90e', '11e1296fbc1748582b5129dc09d930bbfe96590562c1f6e8685b81d2a0c34a39'),
  (417803, 4178, 3, '第3章 数据链路层', '计算机网络（第8版）第3章 数据链路层', 50856, 58596, 1, 7003003, '计算机网络第八版谢希仁-第八版（1）.docx', '3c2d3a54f13e0534de99798da9f669e34b0db028749fbf2226e413becd01a90e', 'e579d99ed25d5dc2aa3c51d8d07ad703c4a6be8a970a86493c6cbe67dc6358e4'),
  (417804, 4178, 4, '第4章 网络层', '计算机网络（第8版）第4章 网络层', 108938, 129276, 1, 7003004, '计算机网络第八版谢希仁-第八版（1）.docx', '3c2d3a54f13e0534de99798da9f669e34b0db028749fbf2226e413becd01a90e', '458e543bd39efd2fa6617b1aed488f5a8bd9a8c624c418d83634f046d5a6c5b0'),
  (417805, 4178, 5, '第5章 运输层', '计算机网络（第8版）第5章 运输层', 51767, 65785, 1, 7003006, '计算机网络第八版谢希仁-第八版（1）.docx', '3c2d3a54f13e0534de99798da9f669e34b0db028749fbf2226e413becd01a90e', '9eb6a084fff9bd2f1c26d5fa6f7a760f73b17f253b37bf1a1841e4140abccd86'),
  (417806, 4178, 6, '第6章 应用层', '计算机网络（第8版）第6章 应用层', 89655, 102015, 1, 7003007, '计算机网络第八版谢希仁-第八版（1）.docx', '3c2d3a54f13e0534de99798da9f669e34b0db028749fbf2226e413becd01a90e', '24befba4c887784c732435e30c8fa582877854c5185a8175fe7a60bfe51c54b1'),
  (417807, 4178, 7, '第7章 网络安全', '计算机网络（第8版）第7章 网络安全', 43442, 49926, 1, 7003008, '计算机网络第八版谢希仁-第八版（1）.docx', '3c2d3a54f13e0534de99798da9f669e34b0db028749fbf2226e413becd01a90e', 'afb7d26c7e03c8b5945074ab25c3bfbc24dac104a0900134c255ebe13fd3a9c1'),
  (417808, 4178, 8, '第8章 互联网上的音频/视频服务', '计算机网络（第8版）第8章 互联网上的音频/视频服务', 37908, 44528, 1, 7003009, '计算机网络第八版谢希仁-第八版（1）.docx', '3c2d3a54f13e0534de99798da9f669e34b0db028749fbf2226e413becd01a90e', 'ed5209c8d9b31f4c057bdce64ebbb1cde6ded878eed0f84e3079e67c8da176e6'),
  (417809, 4178, 9, '第9章 无线网络和移动网络', '计算机网络（第8版）第9章 无线网络和移动网络', 52067, 105202, 1, 7003010, '计算机网络第八版谢希仁-第八版（1）.docx', '3c2d3a54f13e0534de99798da9f669e34b0db028749fbf2226e413becd01a90e', '7d2ad1056eb9c616a870de8c5fc1f9ddb0359d4b6e50a0d7502a56f89be369d8')
ON DUPLICATE KEY UPDATE
    title = VALUES(title),
    document_name = VALUES(document_name),
    content_chars = VALUES(content_chars),
    raw_chars = VALUES(raw_chars),
    exercises_trimmed = VALUES(exercises_trimmed),
    platform_chapter_id = VALUES(platform_chapter_id),
    source_file = VALUES(source_file),
    source_sha256 = VALUES(source_sha256),
    content_sha256 = VALUES(content_sha256);
