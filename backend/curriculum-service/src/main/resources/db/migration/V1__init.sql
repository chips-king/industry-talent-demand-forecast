-- curriculum_db initial schema (TABLE-29..42)
CREATE TABLE program (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    program_code VARBINARY(96) NOT NULL,
    program_name VARCHAR(200) NOT NULL,
    direction_name VARCHAR(200) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_program_code (program_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE engineering_stage (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    stage_code VARBINARY(96) NOT NULL,
    stage_name VARCHAR(120) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_engineering_stage_code (stage_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE practice_project (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    program_id BIGINT UNSIGNED NOT NULL,
    project_name VARCHAR(255) NOT NULL,
    case_content LONGTEXT NOT NULL,
    state_code VARCHAR(32) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_practice_project_program_id (program_id),
    CONSTRAINT fk_practice_project_program_id FOREIGN KEY (program_id) REFERENCES program (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE project_stage (
    project_id BIGINT UNSIGNED NOT NULL,
    stage_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (project_id, stage_id),
    KEY idx_project_stage_stage_id (stage_id),
    CONSTRAINT fk_project_stage_project_id FOREIGN KEY (project_id) REFERENCES practice_project (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_project_stage_stage_id FOREIGN KEY (stage_id) REFERENCES engineering_stage (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE practice_resource (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id BIGINT UNSIGNED NOT NULL,
    resource_name VARCHAR(255) NOT NULL,
    resource_ref TEXT NOT NULL,
    state_code VARCHAR(32) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_practice_resource_project_id (project_id),
    CONSTRAINT fk_practice_resource_project_id FOREIGN KEY (project_id) REFERENCES practice_project (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE program_adjustment (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    program_id BIGINT UNSIGNED NOT NULL,
    report_id BIGINT UNSIGNED NULL,
    reviewer_id BIGINT UNSIGNED NULL,
    delivery_year SMALLINT UNSIGNED NOT NULL,
    suggestion TEXT NOT NULL,
    review_state VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    reviewed_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    KEY idx_program_adjustment_program_id (program_id),
    CONSTRAINT fk_program_adjustment_program_id FOREIGN KEY (program_id) REFERENCES program (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE adjustment_project (
    adjustment_id BIGINT UNSIGNED NOT NULL,
    project_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (adjustment_id, project_id),
    KEY idx_adjustment_project_project_id (project_id),
    CONSTRAINT fk_adjustment_project_adjustment_id FOREIGN KEY (adjustment_id) REFERENCES program_adjustment (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_adjustment_project_project_id FOREIGN KEY (project_id) REFERENCES practice_project (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE curriculum_scheme (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    program_id BIGINT UNSIGNED NOT NULL,
    scheme_name VARCHAR(200) NOT NULL,
    scheme_version VARBINARY(96) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_curriculum_scheme_version (program_id, scheme_version),
    CONSTRAINT fk_curriculum_scheme_program_id FOREIGN KEY (program_id) REFERENCES program (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE course (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    course_code VARBINARY(96) NOT NULL,
    course_name VARCHAR(200) NOT NULL,
    current_revision_id BIGINT UNSIGNED NULL,
    state_code VARCHAR(32) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_course_code (course_code),
    KEY idx_course_current_revision_id (current_revision_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE curriculum_course (
    scheme_id BIGINT UNSIGNED NOT NULL,
    course_id BIGINT UNSIGNED NOT NULL,
    PRIMARY KEY (scheme_id, course_id),
    KEY idx_curriculum_course_course_id (course_id),
    CONSTRAINT fk_curriculum_course_scheme_id FOREIGN KEY (scheme_id) REFERENCES curriculum_scheme (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_curriculum_course_course_id FOREIGN KEY (course_id) REFERENCES course (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE course_update_submission (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    course_id BIGINT UNSIGNED NOT NULL,
    previous_submission_id BIGINT UNSIGNED NULL,
    submitter_id BIGINT UNSIGNED NOT NULL,
    proposal_content LONGTEXT NOT NULL,
    submitted_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_submission_previous (previous_submission_id),
    KEY idx_course_update_submission_course_id (course_id),
    CONSTRAINT fk_course_update_submission_course_id FOREIGN KEY (course_id) REFERENCES course (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_course_update_submission_previous_submission_id FOREIGN KEY (previous_submission_id) REFERENCES course_update_submission (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE course_update_review (
    submission_id BIGINT UNSIGNED NOT NULL,
    reviewer_id BIGINT UNSIGNED NOT NULL,
    decision_code VARCHAR(32) NOT NULL,
    reason TEXT NULL,
    reviewed_at DATETIME(6) NOT NULL,
    PRIMARY KEY (submission_id),
    CONSTRAINT fk_course_update_review_submission_id FOREIGN KEY (submission_id) REFERENCES course_update_submission (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE course_revision (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    course_id BIGINT UNSIGNED NOT NULL,
    source_submission_id BIGINT UNSIGNED NULL,
    revision_no INT UNSIGNED NOT NULL,
    content LONGTEXT NOT NULL,
    effective_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_course_revision_number (course_id, revision_no),
    KEY idx_course_revision_source_submission_id (source_submission_id),
    CONSTRAINT fk_course_revision_course_id FOREIGN KEY (course_id) REFERENCES course (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_course_revision_source_submission_id FOREIGN KEY (source_submission_id) REFERENCES course_update_submission (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE knowledge_skill_point (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    course_revision_id BIGINT UNSIGNED NOT NULL,
    point_name VARCHAR(255) NOT NULL,
    content TEXT NOT NULL,
    PRIMARY KEY (id),
    KEY idx_knowledge_skill_point_course_revision_id (course_revision_id),
    CONSTRAINT fk_knowledge_skill_point_course_revision_id FOREIGN KEY (course_revision_id) REFERENCES course_revision (id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Add circular FK after both course and course_revision exist
ALTER TABLE course
    ADD CONSTRAINT fk_course_current_revision_id
    FOREIGN KEY (current_revision_id) REFERENCES course_revision (id) ON DELETE RESTRICT ON UPDATE RESTRICT;

-- Seed 5 standard software engineering stages
INSERT INTO engineering_stage (stage_code, stage_name) VALUES
    ('REQUIREMENTS', '需求分析'),
    ('DESIGN', '系统设计'),
    ('IMPLEMENTATION', '编码实现'),
    ('TESTING', '测试验证'),
    ('DEPLOYMENT_OPS', '部署运维');
