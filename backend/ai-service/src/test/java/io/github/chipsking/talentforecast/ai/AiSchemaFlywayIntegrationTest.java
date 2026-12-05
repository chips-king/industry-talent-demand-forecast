package io.github.chipsking.talentforecast.ai;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AiSchemaFlywayIntegrationTest extends AbstractAiMysqlTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void ac04AndAc05ShouldCreateAll2AiTablesAndSeedCapabilitiesAndBaselineModels() {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables " +
                        "WHERE table_schema = DATABASE() AND table_name <> 'flyway_schema_history' ORDER BY table_name",
                String.class
        );
        assertThat(tables).containsExactlyInAnyOrder("ai_capability", "model_config_version");

        List<String> capabilities = jdbcTemplate.queryForList(
                "SELECT CAST(capability_code AS CHAR) FROM ai_capability ORDER BY id",
                String.class
        );
        assertThat(capabilities).containsExactlyInAnyOrder(
                "SKILL_EXTRACTION",
                "SKILL_TAG_MAPPING",
                "FIELD_MAPPING",
                "DEMAND_FORECAST",
                "REPORT_SUMMARY"
        );

        List<String> forecastModels = jdbcTemplate.queryForList(
                "SELECT CONCAT(CAST(m.model_key AS CHAR), ':', CAST(m.version_key AS CHAR)) " +
                        "FROM model_config_version m JOIN ai_capability c ON m.capability_id = c.id " +
                        "WHERE c.capability_code = 'DEMAND_FORECAST' AND m.state_code = 'ACTIVE'",
                String.class
        );
        assertThat(forecastModels).contains("LINEAR_TREND:v1", "MOVING_AVG_3:v1", "NAIVE:v1");

        List<String> columns = jdbcTemplate.queryForList(
                "SELECT column_name FROM information_schema.columns " +
                        "WHERE table_schema = DATABASE() AND table_name = 'model_config_version'",
                String.class
        );
        assertThat(columns).contains("api_key_ciphertext", "api_key_masked");

        Long nonNullKeys = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM model_config_version WHERE api_key_ciphertext IS NOT NULL OR api_key_masked IS NOT NULL",
                Long.class
        );
        assertThat(nonNullKeys).isZero();
    }

    @Test
    void ac04AndAc05ShouldEnforceCapabilityFkAndModelVersionUniqueConstraint() {
        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO model_config_version (capability_id, model_key, version_key, config_ref, state_code) " +
                        "VALUES (999999999, ?, ?, 'builtin://test', 'ACTIVE')",
                "BAD_MODEL".getBytes(StandardCharsets.UTF_8),
                "v1".getBytes(StandardCharsets.UTF_8)
        )).isInstanceOf(DataIntegrityViolationException.class);

        Long forecastCapId = jdbcTemplate.queryForObject(
                "SELECT id FROM ai_capability WHERE capability_code = 'DEMAND_FORECAST'",
                Long.class
        );
        assertThat(forecastCapId).isNotNull();

        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO model_config_version (capability_id, model_key, version_key, config_ref, state_code) " +
                        "VALUES (?, ?, ?, 'builtin://dup', 'ACTIVE')",
                forecastCapId,
                "LINEAR_TREND".getBytes(StandardCharsets.UTF_8),
                "v1".getBytes(StandardCharsets.UTF_8)
        )).isInstanceOf(DataIntegrityViolationException.class);
    }
}
