package io.github.chipsking.talentforecast.curriculum;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class CurriculumSchemaFlywayIntegrationTest extends AbstractCurriculumMysqlTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void ac06ToAc09ShouldCreateAll14CurriculumTablesAndSeed5EngineeringStages() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables " +
                        "WHERE table_schema = DATABASE() AND table_name <> 'flyway_schema_history' ORDER BY table_name",
                String.class
        );
        assertThat(tables).containsExactlyInAnyOrder(
                "program",
                "program_adjustment",
                "adjustment_project",
                "curriculum_scheme",
                "course",
                "curriculum_course",
                "course_revision",
                "knowledge_skill_point",
                "course_update_submission",
                "course_update_review",
                "practice_project",
                "engineering_stage",
                "project_stage",
                "practice_resource"
        );

        List<String> stageCodes = jdbcTemplate.queryForList(
                "SELECT CAST(stage_code AS CHAR) FROM engineering_stage ORDER BY id",
                String.class
        );
        assertThat(stageCodes).containsExactlyInAnyOrder(
                "REQUIREMENTS",
                "DESIGN",
                "IMPLEMENTATION",
                "TESTING",
                "DEPLOYMENT_OPS"
        );
    }

    @Test
    void ac07AndAc08ShouldEnforceCourseCircularFkAndResubmissionUniqueConstraint() {
        byte[] courseCode = ("COURSE_" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO course (course_code, course_name, current_revision_id, state_code) " +
                        "VALUES (?, 'Bad FK Course', 999999999, 'ACTIVE')",
                courseCode
        )).isInstanceOf(DataIntegrityViolationException.class);

        jdbcTemplate.update(
                "INSERT INTO course (course_code, course_name, state_code) VALUES (?, 'Software Engineering', 'ACTIVE')",
                courseCode
        );
        Long courseId = jdbcTemplate.queryForObject(
                "SELECT id FROM course WHERE course_code = ?",
                Long.class,
                courseCode
        );
        assertThat(courseId).isNotNull();

        try {
            jdbcTemplate.update(
                    "INSERT INTO course_update_submission (course_id, previous_submission_id, submitter_id, proposal_content, submitted_at) " +
                            "VALUES (?, NULL, 1001, 'initial proposal', NOW(6))",
                    courseId
            );
            Long firstSubId = jdbcTemplate.queryForObject(
                    "SELECT id FROM course_update_submission WHERE course_id = ? ORDER BY id DESC LIMIT 1",
                    Long.class,
                    courseId
            );
            assertThat(firstSubId).isNotNull();

            jdbcTemplate.update(
                    "INSERT INTO course_update_submission (course_id, previous_submission_id, submitter_id, proposal_content, submitted_at) " +
                            "VALUES (?, ?, 1001, 'resubmission 1', NOW(6))",
                    courseId,
                    firstSubId
            );

            assertThatThrownBy(() -> jdbcTemplate.update(
                    "INSERT INTO course_update_submission (course_id, previous_submission_id, submitter_id, proposal_content, submitted_at) " +
                            "VALUES (?, ?, 1001, 'duplicate resubmission', NOW(6))",
                    courseId,
                    firstSubId
            )).isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbcTemplate.update("UPDATE course_update_submission SET previous_submission_id = NULL WHERE course_id = ?", courseId);
            jdbcTemplate.update("DELETE FROM course_update_submission WHERE course_id = ?", courseId);
            jdbcTemplate.update("DELETE FROM course WHERE id = ?", courseId);
        }
    }
}
