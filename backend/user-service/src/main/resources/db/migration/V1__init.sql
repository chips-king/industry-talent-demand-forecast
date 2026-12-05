-- user_db initial schema (TABLE-01..08, TABLE-43)
CREATE TABLE user_account (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    account_key VARBINARY(255) NOT NULL,
    display_name VARCHAR(200) NOT NULL,
    state_code VARCHAR(32) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    credential_version BIGINT UNSIGNED NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_account_key (account_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE role (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    role_code VARBINARY(96) NOT NULL,
    role_name VARCHAR(100) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_role_code (role_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_role (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id BIGINT UNSIGNED NOT NULL,
    role_id BIGINT UNSIGNED NOT NULL,
    granted_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    KEY idx_user_role_user_id (user_id),
    KEY idx_user_role_role_id (role_id),
    CONSTRAINT fk_user_role_user_id FOREIGN KEY (user_id) REFERENCES user_account (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_user_role_role_id FOREIGN KEY (role_id) REFERENCES role (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE role_permission (
    role_id BIGINT UNSIGNED NOT NULL,
    permission_code VARBINARY(96) NOT NULL,
    PRIMARY KEY (role_id, permission_code),
    CONSTRAINT fk_role_permission_role_id FOREIGN KEY (role_id) REFERENCES role (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE role_data_scope (
    role_id BIGINT UNSIGNED NOT NULL,
    scope_type VARCHAR(32) NOT NULL,
    scope_key VARBINARY(255) NOT NULL,
    PRIMARY KEY (role_id, scope_type, scope_key),
    CONSTRAINT fk_role_data_scope_role_id FOREIGN KEY (role_id) REFERENCES role (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE audit_event (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    actor_id BIGINT UNSIGNED NULL,
    event_type VARCHAR(64) NOT NULL,
    target_ref TEXT NULL,
    result_code VARCHAR(32) NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    detail TEXT NULL,
    source_service VARBINARY(64) NULL,
    source_event_id BINARY(16) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_audit_event_source (source_service, source_event_id),
    KEY idx_audit_event_actor_id (actor_id),
    CONSTRAINT fk_audit_event_actor_id FOREIGN KEY (actor_id) REFERENCES user_account (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE critical_operation (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    initiator_id BIGINT UNSIGNED NOT NULL,
    operation_code VARCHAR(64) NOT NULL,
    target_ref TEXT NOT NULL,
    requested_at DATETIME(6) NOT NULL,
    state_code VARCHAR(32) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_critical_operation_initiator_id (initiator_id),
    CONSTRAINT fk_critical_operation_initiator_id FOREIGN KEY (initiator_id) REFERENCES user_account (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE critical_review (
    operation_id BIGINT UNSIGNED NOT NULL,
    reviewer_id BIGINT UNSIGNED NOT NULL,
    decision_code VARCHAR(32) NOT NULL,
    reason TEXT NULL,
    reviewed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (operation_id, reviewer_id),
    KEY idx_critical_review_reviewer_id (reviewer_id),
    CONSTRAINT fk_critical_review_operation_id FOREIGN KEY (operation_id) REFERENCES critical_operation (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_critical_review_reviewer_id FOREIGN KEY (reviewer_id) REFERENCES user_account (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE system_config (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    config_key VARBINARY(128) NOT NULL,
    config_value TEXT NOT NULL,
    description VARCHAR(255) NULL,
    updated_by BIGINT UNSIGNED NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_system_config_key (config_key),
    KEY idx_system_config_updated_by (updated_by),
    CONSTRAINT fk_system_config_updated_by FOREIGN KEY (updated_by) REFERENCES user_account (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Seed default roles (three-role separation + business roles)
INSERT INTO role (role_code, role_name) VALUES
    ('SYSTEM_ADMIN', '系统管理员'),
    ('SECURITY_ADMIN', '安全管理员'),
    ('AUDITOR', '审计员'),
    ('PROGRAM_DIRECTOR', '专业负责人'),
    ('TEACHER', '教师'),
    ('DATA_ANALYST', '数据分析员');

-- Seed default role permissions (AUDITOR is strictly read-only on audit)
INSERT INTO role_permission (role_id, permission_code)
SELECT id, perm FROM role JOIN (
    SELECT 'SYSTEM_ADMIN' AS rc, 'user:read' AS perm UNION ALL
    SELECT 'SYSTEM_ADMIN', 'user:create' UNION ALL
    SELECT 'SYSTEM_ADMIN', 'user:disable' UNION ALL
    SELECT 'SYSTEM_ADMIN', 'system_config:read' UNION ALL
    SELECT 'SYSTEM_ADMIN', 'system_config:write' UNION ALL
    SELECT 'SYSTEM_ADMIN', 'critical_operation:read' UNION ALL
    SELECT 'SYSTEM_ADMIN', 'critical_operation:initiate' UNION ALL
    SELECT 'SYSTEM_ADMIN', 'critical_operation:review' UNION ALL
    SELECT 'SECURITY_ADMIN', 'user:read' UNION ALL
    SELECT 'SECURITY_ADMIN', 'role:read' UNION ALL
    SELECT 'SECURITY_ADMIN', 'role:assign' UNION ALL
    SELECT 'SECURITY_ADMIN', 'access_policy:write' UNION ALL
    SELECT 'SECURITY_ADMIN', 'critical_operation:read' UNION ALL
    SELECT 'SECURITY_ADMIN', 'critical_operation:initiate' UNION ALL
    SELECT 'SECURITY_ADMIN', 'critical_operation:review' UNION ALL
    SELECT 'AUDITOR', 'audit:read' UNION ALL
    SELECT 'AUDITOR', 'audit:export' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'dashboard:read' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'posting:read' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'skill:read' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'forecast:read' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'report:read' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'report:write' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'report:export' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'program_adjustment:read' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'program_adjustment:write' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'program_adjustment:review' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'curriculum:read' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'curriculum:write' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'course:read' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'course_revision:write' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'course_submission:read' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'course_submission:review' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'practice_project:read' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'practice_project:write' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'resource:download' UNION ALL
    SELECT 'TEACHER', 'dashboard:read' UNION ALL
    SELECT 'TEACHER', 'posting:read' UNION ALL
    SELECT 'TEACHER', 'skill:read' UNION ALL
    SELECT 'TEACHER', 'forecast:read' UNION ALL
    SELECT 'TEACHER', 'report:read' UNION ALL
    SELECT 'TEACHER', 'curriculum:read' UNION ALL
    SELECT 'TEACHER', 'course:read' UNION ALL
    SELECT 'TEACHER', 'course_submission:read' UNION ALL
    SELECT 'TEACHER', 'course_submission:write' UNION ALL
    SELECT 'TEACHER', 'practice_project:read' UNION ALL
    SELECT 'TEACHER', 'resource:download' UNION ALL
    SELECT 'DATA_ANALYST', 'dashboard:read' UNION ALL
    SELECT 'DATA_ANALYST', 'data_source:read' UNION ALL
    SELECT 'DATA_ANALYST', 'data_source:write' UNION ALL
    SELECT 'DATA_ANALYST', 'ingestion:read' UNION ALL
    SELECT 'DATA_ANALYST', 'ingestion:write' UNION ALL
    SELECT 'DATA_ANALYST', 'quality:read' UNION ALL
    SELECT 'DATA_ANALYST', 'quality:write' UNION ALL
    SELECT 'DATA_ANALYST', 'posting:read' UNION ALL
    SELECT 'DATA_ANALYST', 'posting:merge' UNION ALL
    SELECT 'DATA_ANALYST', 'skill:read' UNION ALL
    SELECT 'DATA_ANALYST', 'skill:write' UNION ALL
    SELECT 'DATA_ANALYST', 'model_config:read' UNION ALL
    SELECT 'DATA_ANALYST', 'model_config:write' UNION ALL
    SELECT 'DATA_ANALYST', 'forecast:read' UNION ALL
    SELECT 'DATA_ANALYST', 'forecast:write' UNION ALL
    SELECT 'DATA_ANALYST', 'report:read' UNION ALL
    SELECT 'DATA_ANALYST', 'report:write' UNION ALL
    SELECT 'DATA_ANALYST', 'report:export'
) p ON role.role_code = p.rc;

-- Seed default role data scopes
INSERT INTO role_data_scope (role_id, scope_type, scope_key)
SELECT id, st, sk FROM role JOIN (
    SELECT 'SYSTEM_ADMIN' AS rc, 'SYSTEM_SCOPE' AS st, 'ALL' AS sk UNION ALL
    SELECT 'SECURITY_ADMIN', 'SECURITY_SCOPE', 'ALL' UNION ALL
    SELECT 'AUDITOR', 'AUDIT_SCOPE', 'ALL' UNION ALL
    SELECT 'PROGRAM_DIRECTOR', 'REGION_GROUP', 'YRD_IT_SERVICE' UNION ALL
    SELECT 'TEACHER', 'REGION_GROUP', 'YRD_IT_SERVICE' UNION ALL
    SELECT 'DATA_ANALYST', 'REGION_GROUP', 'YRD_IT_SERVICE'
) s ON role.role_code = s.rc;

-- Seed system_config defaults (plan.md §6)
INSERT INTO system_config (config_key, config_value, description, updated_by, updated_at) VALUES
    ('security.dual_review.required_reviewers', '1', '关键操作所需独立复核人数阈值（默认 1 发起 + 1 独立复核）', NULL, CURRENT_TIMESTAMP(6)),
    ('security.dual_review.critical_operations', '["ACCOUNT_DISABLE","ROLE_ASSIGNMENT","ACCESS_POLICY_UPDATE"]', '受双人复核约束的关键操作类型清单', NULL, CURRENT_TIMESTAMP(6)),
    ('quality.score.deduction_rules', '{"base":100,"missing_required":20,"missing_salary":10,"duplicate_record":30,"format_anomaly":15,"min":0}', '数据质量评分默认扣分规则（满分 100）', NULL, CURRENT_TIMESTAMP(6)),
    ('forecast.min_periods', '3', '预测模型训练输入最少有效观测月数', NULL, CURRENT_TIMESTAMP(6)),
    ('forecast.default_model', 'LINEAR_TREND', '默认人才需求预测基线模型标识', NULL, CURRENT_TIMESTAMP(6)),
    ('forecast.alert.mom_change_threshold', '0.20', '预测预警环比变化幅度阈值（相对上个有效观测月实测值）', NULL, CURRENT_TIMESTAMP(6)),
    ('program_adjustment.annual_min_items', '4', '年度专业调整建议及配套项目默认最低交付条目数', NULL, CURRENT_TIMESTAMP(6));
