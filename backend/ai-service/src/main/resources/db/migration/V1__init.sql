-- ai_db initial schema (TABLE-09, TABLE-10)
CREATE TABLE ai_capability (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    capability_code VARBINARY(96) NOT NULL,
    capability_name VARCHAR(200) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_capability_code (capability_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE model_config_version (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    capability_id BIGINT UNSIGNED NOT NULL,
    model_key VARBINARY(128) NOT NULL,
    version_key VARBINARY(128) NOT NULL,
    config_ref TEXT NOT NULL,
    state_code VARCHAR(32) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_model_config_version (capability_id, model_key, version_key),
    CONSTRAINT fk_model_config_version_capability_id FOREIGN KEY (capability_id) REFERENCES ai_capability (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Seed AI capabilities
INSERT INTO ai_capability (capability_code, capability_name) VALUES
    ('SKILL_EXTRACTION', '岗位技能抽取'),
    ('SKILL_TAG_MAPPING', '技能标签归一化建议'),
    ('FIELD_MAPPING', '异构样本字段映射建议'),
    ('DEMAND_FORECAST', '人才需求基线预测'),
    ('REPORT_SUMMARY', '分析与年度报告摘要生成');

-- Seed built-in statistical baseline model versions (no credentials persisted)
INSERT INTO model_config_version (capability_id, model_key, version_key, config_ref, state_code)
SELECT c.id, m.model_key, m.version_key, m.config_ref, 'ACTIVE'
FROM ai_capability c
JOIN (
    SELECT 'LINEAR_TREND' AS model_key, 'v1' AS version_key, 'builtin://forecast/linear-trend-v1' AS config_ref UNION ALL
    SELECT 'MOVING_AVG_3', 'v1', 'builtin://forecast/moving-avg-3-v1' UNION ALL
    SELECT 'NAIVE', 'v1', 'builtin://forecast/naive-v1'
) m
WHERE c.capability_code = 'DEMAND_FORECAST';
