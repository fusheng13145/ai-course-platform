-- D-06 开放 API / Webhook / 多租户扩展点
-- 仅新增表带 tenant_id（默认 1=default），不回改既有业务表；单校主链保持 default 租户。
CREATE TABLE tenants (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(64) NOT NULL COMMENT '租户编码',
    name VARCHAR(128) NOT NULL COMMENT '租户名称',
    is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    UNIQUE KEY uk_tenants_code (code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '租户（多租户扩展点）';

INSERT INTO tenants (id, code, name, is_active) VALUES (1, 'default', '默认租户', 1);

CREATE TABLE open_api_keys (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '租户ID（tenants.id）',
    name VARCHAR(128) NOT NULL COMMENT '密钥名称/用途',
    key_prefix VARCHAR(24) NOT NULL COMMENT '密钥前缀（仅用于展示）',
    key_hash CHAR(64) NOT NULL COMMENT '密钥 SHA-256 摘要（不存明文）',
    scopes VARCHAR(255) NOT NULL DEFAULT 'read' COMMENT '权限范围，逗号分隔',
    owner_user_id BIGINT NULL COMMENT '创建人 users.id',
    is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否有效',
    expires_at DATETIME NULL COMMENT '过期时间，空为长期',
    last_used_at DATETIME NULL COMMENT '最近使用时间',
    revoked_at DATETIME NULL COMMENT '撤销时间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    UNIQUE KEY uk_open_api_keys_hash (key_hash),
    KEY idx_open_api_keys_tenant (tenant_id),
    CONSTRAINT fk_open_api_keys_tenant FOREIGN KEY (tenant_id) REFERENCES tenants(id) ON DELETE RESTRICT
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '开放 API 密钥（只读开放接口鉴权）';

CREATE TABLE open_api_webhooks (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '租户ID（tenants.id）',
    name VARCHAR(128) NOT NULL COMMENT '订阅名称',
    url VARCHAR(1024) NOT NULL COMMENT '回调地址（http/https）',
    event_types VARCHAR(500) NOT NULL COMMENT '订阅事件类型，逗号分隔；* 表示全部',
    secret_cipher VARCHAR(512) NOT NULL COMMENT '签名密钥密文',
    is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用',
    created_by BIGINT NULL COMMENT '创建人 users.id',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    KEY idx_open_api_webhooks_tenant (tenant_id, is_active),
    CONSTRAINT fk_open_api_webhooks_tenant FOREIGN KEY (tenant_id) REFERENCES tenants(id) ON DELETE RESTRICT
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '开放 API Webhook 订阅';

CREATE TABLE open_api_webhook_deliveries (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    tenant_id BIGINT NOT NULL DEFAULT 1 COMMENT '租户ID',
    webhook_id BIGINT NOT NULL COMMENT '订阅ID（open_api_webhooks.id）',
    event_type VARCHAR(100) NOT NULL COMMENT '事件类型',
    payload LONGTEXT NOT NULL COMMENT '事件 JSON 载荷',
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SUCCESS/DEAD',
    attempts INT NOT NULL DEFAULT 0 COMMENT '已尝试次数',
    next_retry_at DATETIME NULL COMMENT '下次重试时间',
    last_status_code INT NULL COMMENT '最近 HTTP 状态码',
    last_error VARCHAR(500) NULL COMMENT '最近失败原因',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    KEY idx_open_api_delivery_pending (status, next_retry_at),
    KEY idx_open_api_delivery_webhook (webhook_id),
    CONSTRAINT fk_open_api_delivery_webhook FOREIGN KEY (webhook_id) REFERENCES open_api_webhooks(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci COMMENT = '开放 API Webhook 投递记录（重试/死信）';
