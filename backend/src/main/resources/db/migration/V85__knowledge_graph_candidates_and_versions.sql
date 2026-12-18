-- V85 知识图谱候选隔离区、审核批次与发布版本（X-01 Phase B）
-- 只新增隔离/版本表，不修改现有生产图谱表结构与数据。

CREATE TABLE IF NOT EXISTS knowledge_graph_candidate_batches (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    batch_key VARCHAR(128) NOT NULL,
    input_manifest_json JSON NOT NULL,
    extractor VARCHAR(32) NOT NULL,
    model_name VARCHAR(128) NULL,
    prompt_version VARCHAR(128) NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'CREATED',
    created_by BIGINT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_kg_candidate_batch_course_key (course_id, batch_key),
    KEY idx_kg_candidate_batch_course_status (course_id, status)
);

CREATE TABLE IF NOT EXISTS knowledge_graph_candidates (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    batch_id BIGINT NOT NULL,
    course_id BIGINT NOT NULL,
    entity_type VARCHAR(16) NOT NULL,
    candidate_key VARCHAR(255) NOT NULL,
    payload_json JSON NOT NULL,
    source_refs_json JSON NOT NULL,
    extractor VARCHAR(32) NOT NULL,
    model_name VARCHAR(128) NULL,
    prompt_version VARCHAR(128) NULL,
    confidence DECIMAL(5,4) NULL,
    dedup_key VARCHAR(255) NOT NULL,
    merge_of BIGINT NULL,
    review_status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    reviewed_by BIGINT NULL,
    reviewed_at DATETIME NULL,
    review_note VARCHAR(512) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_kg_candidate_batch_key (batch_id, candidate_key),
    KEY idx_kg_candidate_course_status (course_id, review_status),
    KEY idx_kg_candidate_dedup (batch_id, dedup_key)
);

CREATE TABLE IF NOT EXISTS knowledge_graph_versions (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    course_id BIGINT NOT NULL,
    version_no INT NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    source_batch_id BIGINT NULL,
    manifest_json JSON NOT NULL,
    node_count INT NOT NULL DEFAULT 0,
    relation_count INT NOT NULL DEFAULT 0,
    created_by BIGINT NULL,
    published_at DATETIME NULL,
    rolled_back_from BIGINT NULL,
    note VARCHAR(512) NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY uk_kg_version_course_no (course_id, version_no),
    KEY idx_kg_version_course_status (course_id, status)
);