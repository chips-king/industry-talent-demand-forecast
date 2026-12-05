package io.github.chipsking.talentforecast.data;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class DataSchemaFlywayIntegrationTest extends AbstractDataMysqlTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void ac01AndAc03ShouldCreateAll19DataTablesAndSeed45YangtzeRiverDeltaRegions() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables " +
                        "WHERE table_schema = DATABASE() AND table_name <> 'flyway_schema_history' ORDER BY table_name",
                String.class
        );
        assertThat(tables).containsExactlyInAnyOrder(
                "data_source",
                "ingestion_task",
                "ingestion_batch",
                "source_record",
                "enterprise",
                "standard_job",
                "region",
                "recruitment_posting",
                "posting_region",
                "posting_source",
                "quality_event",
                "posting_merge_review",
                "skill_tag",
                "posting_skill",
                "forecast_run",
                "forecast_result",
                "forecast_evaluation",
                "analysis_report",
                "skill_extraction_job"
        );

        List<String> provinces = jdbcTemplate.queryForList(
                "SELECT CAST(region_code AS CHAR) FROM region WHERE region_level = 'PROVINCE' ORDER BY region_code",
                String.class
        );
        assertThat(provinces).containsExactly("310000", "320000", "330000", "340000");

        Long cityCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM region WHERE region_level = 'CITY' AND parent_id IS NOT NULL",
                Long.class
        );
        assertThat(cityCount).isEqualTo(41L);

        Long invalidHierarchyCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM region c LEFT JOIN region p ON c.parent_id = p.id " +
                        "WHERE c.region_level = 'CITY' AND (p.id IS NULL OR p.region_level <> 'PROVINCE')",
                Long.class
        );
        assertThat(invalidHierarchyCount).isZero();
    }

    @Test
    void ac01AndAc02ShouldEnforceSourceRecordNotNullDedupAndPostingFks() throws Exception {
        byte[] sourceKey = ("src_" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);
        jdbcTemplate.update(
                "INSERT INTO data_source (source_key, source_name, channel, origin_ref, compliance_basis, state_code) " +
                        "VALUES (?, 'Zhaopin Test', 'TEMPLATE', 'zhaopin-2024.xlsx', 'Academic Authorization', 'ACTIVE')",
                sourceKey
        );
        Long sourceId = jdbcTemplate.queryForObject(
                "SELECT id FROM data_source WHERE source_key = ?",
                Long.class,
                sourceKey
        );
        assertThat(sourceId).isNotNull();

        jdbcTemplate.update(
                "INSERT INTO ingestion_task (source_id, method_code, state_code) VALUES (?, 'TEMPLATE_IMPORT', 'ACTIVE')",
                sourceId
        );
        Long taskId = jdbcTemplate.queryForObject(
                "SELECT id FROM ingestion_task WHERE source_id = ? ORDER BY id DESC LIMIT 1",
                Long.class,
                sourceId
        );
        assertThat(taskId).isNotNull();

        byte[] reqId = "req-flyway-001".getBytes(StandardCharsets.UTF_8);
        jdbcTemplate.update(
                "INSERT INTO ingestion_batch (task_id, input_ref, state_code, accepted_at, request_id) " +
                        "VALUES (?, 'local://sample.xlsx', 'QUEUED', NOW(6), ?)",
                taskId,
                reqId
        );
        Long batchId = jdbcTemplate.queryForObject(
                "SELECT id FROM ingestion_batch WHERE task_id = ? ORDER BY id DESC LIMIT 1",
                Long.class,
                taskId
        );
        assertThat(batchId).isNotNull();

        byte[] contentHash = MessageDigest.getInstance("SHA-256")
                .digest("row-content".getBytes(StandardCharsets.UTF_8));
        byte[] sourceIdentity = MessageDigest.getInstance("SHA-256")
                .digest("sheet1-row1".getBytes(StandardCharsets.UTF_8));

        try {
            // source_identity must be NOT NULL
            assertThatThrownBy(() -> jdbcTemplate.update(
                    "INSERT INTO source_record (source_id, batch_id, collected_at, origin_ref, source_identity, content_hash, raw_fields) " +
                            "VALUES (?, ?, NOW(6), 'sheet1:row1', NULL, ?, '{}')",
                    sourceId,
                    batchId,
                    contentHash
            )).isInstanceOf(DataIntegrityViolationException.class);

            // Duplicate (source_id, source_identity, content_hash) must fail
            jdbcTemplate.update(
                    "INSERT INTO source_record (source_id, batch_id, collected_at, origin_ref, source_identity, content_hash, raw_fields) " +
                            "VALUES (?, ?, NOW(6), 'sheet1:row1', ?, ?, '{}')",
                    sourceId,
                    batchId,
                    sourceIdentity,
                    contentHash
            );
            assertThatThrownBy(() -> jdbcTemplate.update(
                    "INSERT INTO source_record (source_id, batch_id, collected_at, origin_ref, source_identity, content_hash, raw_fields) " +
                            "VALUES (?, ?, NOW(6), 'sheet1:row1', ?, ?, '{}')",
                    sourceId,
                    batchId,
                    sourceIdentity,
                    contentHash
            )).isInstanceOf(DataIntegrityViolationException.class);

            // Invalid posting_region foreign key must fail
            jdbcTemplate.update(
                    "INSERT INTO recruitment_posting (original_job_name, record_state) VALUES ('Java开发工程师', 'ACTIVE')"
            );
            Long postingId = jdbcTemplate.queryForObject(
                    "SELECT id FROM recruitment_posting ORDER BY id DESC LIMIT 1",
                    Long.class
            );
            try {
                assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO posting_region (posting_id, region_id) VALUES (?, 999999999)",
                        postingId
                )).isInstanceOf(DataIntegrityViolationException.class);
            } finally {
                jdbcTemplate.update("DELETE FROM recruitment_posting WHERE id = ?", postingId);
            }
        } finally {
            jdbcTemplate.update("DELETE FROM source_record WHERE source_id = ?", sourceId);
            jdbcTemplate.update("DELETE FROM ingestion_batch WHERE id = ?", batchId);
            jdbcTemplate.update("DELETE FROM ingestion_task WHERE id = ?", taskId);
            jdbcTemplate.update("DELETE FROM data_source WHERE id = ?", sourceId);
        }
    }
}
