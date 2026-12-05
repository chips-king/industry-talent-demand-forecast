-- data_db initial schema (TABLE-11..28, TABLE-44)
CREATE TABLE data_source (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    source_key VARBINARY(96) NOT NULL,
    source_name VARCHAR(200) NOT NULL,
    channel VARCHAR(100) NOT NULL,
    origin_ref TEXT NOT NULL,
    compliance_basis TEXT NOT NULL,
    state_code VARCHAR(32) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_data_source_key (source_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE ingestion_task (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    source_id BIGINT UNSIGNED NOT NULL,
    method_code VARCHAR(32) NOT NULL,
    schedule_ref TEXT NULL,
    incremental_cursor TEXT NULL,
    state_code VARCHAR(32) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_ingestion_task_source_id (source_id),
    CONSTRAINT fk_ingestion_task_source_id FOREIGN KEY (source_id) REFERENCES data_source (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE ingestion_batch (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    task_id BIGINT UNSIGNED NOT NULL,
    input_ref TEXT NOT NULL,
    state_code VARCHAR(32) NOT NULL DEFAULT 'QUEUED',
    accepted_at DATETIME(6) NOT NULL,
    started_at DATETIME(6) NULL,
    finished_at DATETIME(6) NULL,
    result_code VARCHAR(32) NULL,
    total_rows INT UNSIGNED NOT NULL DEFAULT 0,
    processed_rows INT UNSIGNED NOT NULL DEFAULT 0,
    failed_rows INT UNSIGNED NOT NULL DEFAULT 0,
    failure_code VARCHAR(64) NULL,
    failure_reason TEXT NULL,
    request_id VARBINARY(128) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_ingestion_batch_task_id (task_id),
    KEY idx_ingestion_batch_state (state_code, accepted_at),
    CONSTRAINT fk_ingestion_batch_task_id FOREIGN KEY (task_id) REFERENCES ingestion_task (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE source_record (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    source_id BIGINT UNSIGNED NOT NULL,
    batch_id BIGINT UNSIGNED NOT NULL,
    collected_at DATETIME(6) NOT NULL,
    origin_ref TEXT NOT NULL,
    source_identity BINARY(32) NOT NULL,
    content_hash BINARY(32) NOT NULL,
    raw_fields JSON NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_source_record_version (source_id, source_identity, content_hash),
    KEY idx_source_record_batch_id (batch_id),
    CONSTRAINT fk_source_record_source_id FOREIGN KEY (source_id) REFERENCES data_source (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_source_record_batch_id FOREIGN KEY (batch_id) REFERENCES ingestion_batch (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE enterprise (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    enterprise_name VARCHAR(255) NOT NULL,
    identity_type VARBINARY(64) NULL,
    identity_value VARBINARY(191) NULL,
    identity_basis TEXT NOT NULL,
    verified_by_user_id BIGINT UNSIGNED NULL,
    industry_code VARCHAR(64) NULL,
    state_code VARCHAR(32) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_enterprise_verified_identity (identity_type, identity_value)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE standard_job (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    job_name VARCHAR(255) NOT NULL,
    classification_code VARCHAR(64) NULL,
    state_code VARCHAR(32) NOT NULL,
    PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE region (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    parent_id BIGINT UNSIGNED NULL,
    region_code VARBINARY(64) NOT NULL,
    region_name VARCHAR(120) NOT NULL,
    region_level VARCHAR(16) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_region_code (region_code),
    KEY idx_region_parent_id (parent_id),
    CONSTRAINT fk_region_parent_id FOREIGN KEY (parent_id) REFERENCES region (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE recruitment_posting (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    enterprise_id BIGINT UNSIGNED NULL,
    standard_job_id BIGINT UNSIGNED NULL,
    original_job_name VARCHAR(255) NOT NULL,
    job_description LONGTEXT NULL,
    education_requirement VARCHAR(255) NULL,
    experience_requirement VARCHAR(255) NULL,
    salary_text VARCHAR(255) NULL,
    vacancy_count INT UNSIGNED NULL,
    published_date DATE NULL,
    published_at DATETIME(6) NULL,
    record_state VARCHAR(32) NOT NULL,
    merged_into_id BIGINT UNSIGNED NULL,
    salary_min INT UNSIGNED NULL,
    salary_max INT UNSIGNED NULL,
    education_code VARCHAR(32) NULL,
    experience_code VARCHAR(32) NULL,
    PRIMARY KEY (id),
    KEY idx_posting_publication (published_date, published_at, id),
    KEY idx_posting_job_publication (standard_job_id, published_date, published_at, id),
    KEY idx_recruitment_posting_enterprise_id (enterprise_id),
    KEY idx_recruitment_posting_merged_into_id (merged_into_id),
    CONSTRAINT fk_recruitment_posting_enterprise_id FOREIGN KEY (enterprise_id) REFERENCES enterprise (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_recruitment_posting_standard_job_id FOREIGN KEY (standard_job_id) REFERENCES standard_job (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_recruitment_posting_merged_into_id FOREIGN KEY (merged_into_id) REFERENCES recruitment_posting (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE posting_region (
    posting_id BIGINT UNSIGNED NOT NULL,
    region_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (posting_id, region_id),
    KEY idx_posting_region_lookup (region_id, posting_id),
    CONSTRAINT fk_posting_region_posting_id FOREIGN KEY (posting_id) REFERENCES recruitment_posting (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_posting_region_region_id FOREIGN KEY (region_id) REFERENCES region (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE posting_source (
    source_record_id BIGINT UNSIGNED NOT NULL,
    posting_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (source_record_id),
    KEY idx_posting_source_posting_id (posting_id),
    CONSTRAINT fk_posting_source_source_record_id FOREIGN KEY (source_record_id) REFERENCES source_record (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_posting_source_posting_id FOREIGN KEY (posting_id) REFERENCES recruitment_posting (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE quality_event (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    source_record_id BIGINT UNSIGNED NOT NULL,
    posting_id BIGINT UNSIGNED NULL,
    preceding_event_id BIGINT UNSIGNED NULL,
    rule_code VARCHAR(64) NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    score DECIMAL(20,6) NULL,
    basis TEXT NOT NULL,
    actor_id BIGINT UNSIGNED NULL,
    occurred_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_quality_event_source_record_id (source_record_id),
    KEY idx_quality_event_posting_id (posting_id),
    KEY idx_quality_event_preceding_event_id (preceding_event_id),
    CONSTRAINT fk_quality_event_source_record_id FOREIGN KEY (source_record_id) REFERENCES source_record (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_quality_event_posting_id FOREIGN KEY (posting_id) REFERENCES recruitment_posting (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_quality_event_preceding_event_id FOREIGN KEY (preceding_event_id) REFERENCES quality_event (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE posting_merge_review (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    candidate_posting_id BIGINT UNSIGNED NOT NULL,
    target_posting_id BIGINT UNSIGNED NOT NULL,
    reviewer_id BIGINT UNSIGNED NOT NULL,
    decision_code VARCHAR(32) NOT NULL,
    evidence JSON NOT NULL,
    reviewed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_posting_merge_review_candidate_posting_id (candidate_posting_id),
    KEY idx_posting_merge_review_target_posting_id (target_posting_id),
    CONSTRAINT fk_posting_merge_review_candidate_posting_id FOREIGN KEY (candidate_posting_id) REFERENCES recruitment_posting (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_posting_merge_review_target_posting_id FOREIGN KEY (target_posting_id) REFERENCES recruitment_posting (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE skill_tag (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    skill_code VARBINARY(96) NOT NULL,
    skill_name VARCHAR(255) NOT NULL,
    kind_code VARCHAR(32) NOT NULL,
    state_code VARCHAR(32) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_skill_tag_code (skill_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE posting_skill (
    posting_id BIGINT UNSIGNED NOT NULL,
    skill_id BIGINT UNSIGNED NOT NULL,
    source_record_id BIGINT UNSIGNED NULL,
    model_config_version_id BIGINT UNSIGNED NULL,
    evidence TEXT NOT NULL,
    state_code VARCHAR(32) NOT NULL,
    PRIMARY KEY (posting_id, skill_id),
    KEY idx_posting_skill_lookup (skill_id, posting_id),
    KEY idx_posting_skill_source_record_id (source_record_id),
    CONSTRAINT fk_posting_skill_posting_id FOREIGN KEY (posting_id) REFERENCES recruitment_posting (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_posting_skill_skill_id FOREIGN KEY (skill_id) REFERENCES skill_tag (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_posting_skill_source_record_id FOREIGN KEY (source_record_id) REFERENCES source_record (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE forecast_run (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    model_config_version_id BIGINT UNSIGNED NOT NULL,
    input_scope JSON NOT NULL,
    state_code VARCHAR(32) NOT NULL DEFAULT 'QUEUED',
    accepted_at DATETIME(6) NOT NULL,
    started_at DATETIME(6) NULL,
    finished_at DATETIME(6) NULL,
    result_code VARCHAR(32) NULL,
    failure_code VARCHAR(64) NULL,
    failure_reason TEXT NULL,
    request_id VARBINARY(128) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_forecast_run_state (state_code, accepted_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE forecast_result (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    forecast_run_id BIGINT UNSIGNED NOT NULL,
    standard_job_id BIGINT UNSIGNED NULL,
    skill_id BIGINT UNSIGNED NULL,
    region_id BIGINT UNSIGNED NULL,
    dimension_key BINARY(32) NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    metric_code VARCHAR(64) NOT NULL,
    metric_value DECIMAL(20,6) NOT NULL,
    rank_no INT UNSIGNED NULL,
    alert_code VARCHAR(32) NULL,
    alert_basis JSON NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_forecast_result_scope (forecast_run_id, metric_code, period_start, period_end, dimension_key),
    KEY idx_forecast_result_standard_job_id (standard_job_id),
    KEY idx_forecast_result_skill_id (skill_id),
    KEY idx_forecast_result_region_id (region_id),
    CONSTRAINT fk_forecast_result_forecast_run_id FOREIGN KEY (forecast_run_id) REFERENCES forecast_run (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_forecast_result_standard_job_id FOREIGN KEY (standard_job_id) REFERENCES standard_job (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_forecast_result_skill_id FOREIGN KEY (skill_id) REFERENCES skill_tag (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_forecast_result_region_id FOREIGN KEY (region_id) REFERENCES region (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE forecast_evaluation (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    forecast_run_id BIGINT UNSIGNED NOT NULL,
    metric_code VARCHAR(64) NOT NULL,
    metric_value DECIMAL(20,6) NULL,
    basis JSON NOT NULL,
    evaluated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_forecast_evaluation_forecast_run_id (forecast_run_id),
    CONSTRAINT fk_forecast_evaluation_forecast_run_id FOREIGN KEY (forecast_run_id) REFERENCES forecast_run (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE analysis_report (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    forecast_run_id BIGINT UNSIGNED NULL,
    author_id BIGINT UNSIGNED NOT NULL,
    report_kind VARCHAR(32) NOT NULL,
    report_year SMALLINT UNSIGNED NULL,
    title VARCHAR(255) NOT NULL,
    basis JSON NOT NULL,
    report_content LONGTEXT NOT NULL,
    state_code VARCHAR(32) NOT NULL DEFAULT 'SUCCEEDED',
    failure_reason TEXT NULL,
    PRIMARY KEY (id),
    KEY idx_analysis_report_forecast_run_id (forecast_run_id),
    KEY idx_analysis_report_state (state_code, report_year),
    CONSTRAINT fk_analysis_report_forecast_run_id FOREIGN KEY (forecast_run_id) REFERENCES forecast_run (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE skill_extraction_job (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    model_config_version_id BIGINT UNSIGNED NOT NULL,
    filter_scope JSON NOT NULL,
    state_code VARCHAR(32) NOT NULL DEFAULT 'QUEUED',
    total_count INT UNSIGNED NOT NULL DEFAULT 0,
    processed_count INT UNSIGNED NOT NULL DEFAULT 0,
    failed_count INT UNSIGNED NOT NULL DEFAULT 0,
    accepted_at DATETIME(6) NOT NULL,
    started_at DATETIME(6) NULL,
    finished_at DATETIME(6) NULL,
    failure_code VARCHAR(64) NULL,
    failure_reason TEXT NULL,
    request_id VARBINARY(128) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_skill_extraction_job_state (state_code, accepted_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Seed Yangtze River Delta regions: 4 provinces/municipality + 41 prefecture-level cities (45 total)
INSERT INTO region (parent_id, region_code, region_name, region_level) VALUES
    (NULL, '310000', '上海市', 'PROVINCE'),
    (NULL, '320000', '江苏省', 'PROVINCE'),
    (NULL, '330000', '浙江省', 'PROVINCE'),
    (NULL, '340000', '安徽省', 'PROVINCE');

SELECT id INTO @prov_sh FROM region WHERE region_code = '310000';
SELECT id INTO @prov_js FROM region WHERE region_code = '320000';
SELECT id INTO @prov_zj FROM region WHERE region_code = '330000';
SELECT id INTO @prov_ah FROM region WHERE region_code = '340000';

INSERT INTO region (parent_id, region_code, region_name, region_level) VALUES
    -- 上海 (1)
    (@prov_sh, '310100', '上海市', 'CITY'),
    -- 江苏 (13)
    (@prov_js, '320100', '南京市', 'CITY'),
    (@prov_js, '320200', '无锡市', 'CITY'),
    (@prov_js, '320300', '徐州市', 'CITY'),
    (@prov_js, '320400', '常州市', 'CITY'),
    (@prov_js, '320500', '苏州市', 'CITY'),
    (@prov_js, '320600', '南通市', 'CITY'),
    (@prov_js, '320700', '连云港市', 'CITY'),
    (@prov_js, '320800', '淮安市', 'CITY'),
    (@prov_js, '320900', '盐城市', 'CITY'),
    (@prov_js, '321000', '扬州市', 'CITY'),
    (@prov_js, '321100', '镇江市', 'CITY'),
    (@prov_js, '321200', '泰州市', 'CITY'),
    (@prov_js, '321300', '宿迁市', 'CITY'),
    -- 浙江 (11)
    (@prov_zj, '330100', '杭州市', 'CITY'),
    (@prov_zj, '330200', '宁波市', 'CITY'),
    (@prov_zj, '330300', '温州市', 'CITY'),
    (@prov_zj, '330400', '嘉兴市', 'CITY'),
    (@prov_zj, '330500', '湖州市', 'CITY'),
    (@prov_zj, '330600', '绍兴市', 'CITY'),
    (@prov_zj, '330700', '金华市', 'CITY'),
    (@prov_zj, '330800', '衢州市', 'CITY'),
    (@prov_zj, '330900', '舟山市', 'CITY'),
    (@prov_zj, '331000', '台州市', 'CITY'),
    (@prov_zj, '331100', '丽水市', 'CITY'),
    -- 安徽 (16)
    (@prov_ah, '340100', '合肥市', 'CITY'),
    (@prov_ah, '340200', '芜湖市', 'CITY'),
    (@prov_ah, '340300', '蚌埠市', 'CITY'),
    (@prov_ah, '340400', '淮南市', 'CITY'),
    (@prov_ah, '340500', '马鞍山市', 'CITY'),
    (@prov_ah, '340600', '淮北市', 'CITY'),
    (@prov_ah, '340700', '铜陵市', 'CITY'),
    (@prov_ah, '340800', '安庆市', 'CITY'),
    (@prov_ah, '341000', '黄山市', 'CITY'),
    (@prov_ah, '341100', '滁州市', 'CITY'),
    (@prov_ah, '341200', '阜阳市', 'CITY'),
    (@prov_ah, '341300', '宿州市', 'CITY'),
    (@prov_ah, '341500', '六安市', 'CITY'),
    (@prov_ah, '341600', '亳州市', 'CITY'),
    (@prov_ah, '341700', '池州市', 'CITY'),
    (@prov_ah, '341800', '宣城市', 'CITY');
