-- SC-08：AI 服务总开关与提问内容策略的配置项。
-- 只插入配置行，不改任何既有配置；缺省值 = 现状（服务开启、词表为空、不做拦截）。
INSERT INTO system_configs (config_key, config_value, config_group, config_type, description, is_public, sort_order)
VALUES
  ('ai.service.enabled', 'true', 'ai', 'BOOLEAN', 'AI 服务总开关：false 时问答/生成统一返回 503（运行时生效，无需重启）', 0, 10),
  ('ai.safety.enabled', 'true', 'ai', 'BOOLEAN', 'AI 提问内容策略开关：false 时不做词表拦截', 0, 11),
  ('ai.safety.blocked-terms', '', 'ai', 'STRING', 'AI 提问拦截词（英文逗号/换行分隔，不区分大小写；为空不拦截）', 0, 12)
ON DUPLICATE KEY UPDATE config_key = config_key;