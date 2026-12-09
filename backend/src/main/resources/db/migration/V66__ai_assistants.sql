-- AI 助手配置：管理员维护唯一默认助手，用户可自建个人助手。
-- 默认助手对所有课程（含通用问答）生效，头像为空时前端统一显示平台 Logo。
-- 个人助手仅创建者可见；API Key 只存密文，接口只回传是否已配置，绝不回传明文。
CREATE TABLE ai_assistants (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    name VARCHAR(60) NOT NULL COMMENT '助手名称',
    scope VARCHAR(16) NOT NULL DEFAULT 'PERSONAL' COMMENT 'DEFAULT-管理员默认；PERSONAL-用户自建',
    is_default TINYINT(1) NULL DEFAULT NULL COMMENT '1-唯一默认助手；NULL-非默认',
    owner_user_id BIGINT NULL COMMENT '个人助手创建者；默认助手为空',
    avatar_url VARCHAR(255) NULL COMMENT '头像地址；为空时统一使用平台 Logo',
    persona VARCHAR(1000) NULL COMMENT '人设',
    system_prompt VARCHAR(4000) NULL COMMENT '系统提示词',
    api_provider VARCHAR(32) NOT NULL DEFAULT 'inherit' COMMENT 'inherit/deepseek/openai/qwen/ollama',
    api_base_url VARCHAR(255) NULL COMMENT 'API Base URL；空表示继承服务端配置',
    api_model VARCHAR(80) NULL COMMENT '模型名；空表示继承服务端配置',
    api_key_cipher VARCHAR(512) NULL COMMENT 'API Key 密文（AES-GCM）；接口不回传明文',
    temperature DECIMAL(3,2) NOT NULL DEFAULT 0.70 COMMENT '采样温度 0.00-2.00',
    max_tokens INT NOT NULL DEFAULT 2048 COMMENT '单次最大输出 token',
    history_limit INT NOT NULL DEFAULT 20 COMMENT '随请求携带的历史消息条数 0-40',
    enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '1-启用；0-停用',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_assistant_default (is_default),
    KEY idx_ai_assistant_owner (owner_user_id, enabled, updated_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci
  COMMENT = 'AI 助手配置（默认助手全局一致，个人助手仅创建者可见）';

INSERT INTO ai_assistants
    (name, scope, is_default, owner_user_id, avatar_url, persona, system_prompt,
     api_provider, api_base_url, api_model, api_key_cipher,
     temperature, max_tokens, history_limit, enabled)
VALUES
    ('AI 助教', 'DEFAULT', 1, NULL, NULL,
     '耐心、严谨的课程学习助手，先讲清概念再给例子。',
     '你是课程 AI 助教。回答必须准确、简洁，优先依据课程资料与知识图谱；资料不足时明确说明，不编造事实。',
     'inherit', NULL, NULL, NULL, 0.70, 2048, 20, 1);
