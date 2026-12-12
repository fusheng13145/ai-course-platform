-- SC-04b：课程语料版本 + AI 消息快照
-- 目的：答案可反查“哪一版语料”。版本由构建时候选文档名称与内容计算，重复构建同语料不变。
CREATE TABLE IF NOT EXISTS course_corpus_versions (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    course_id BIGINT NOT NULL COMMENT '课程ID',
    version VARCHAR(32) NOT NULL COMMENT '候选文档内容指纹（SHA-256 前16位）',
    doc_count INT NOT NULL DEFAULT 0 COMMENT '构建时纳入的文档数',
    built_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '最近一次成功构建时间',
    UNIQUE KEY uk_corpus_version_course (course_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='课程语料版本（知识库构建指纹）';

ALTER TABLE ai_chat_messages
    ADD COLUMN corpus_version VARCHAR(32) NULL COMMENT '回答时的课程语料版本；未绑定课程/历史数据为空'
        AFTER sources_json;