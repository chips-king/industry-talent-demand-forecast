package io.github.chipsking.talentforecast.user;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class UserSchemaFlywayIntegrationTest extends AbstractUserMysqlTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void ac11ShouldCreateAll9UserTablesAndSeedRolesAndSystemConfig() throws Exception {
        List<String> tables = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables " +
                        "WHERE table_schema = DATABASE() AND table_name <> 'flyway_schema_history' ORDER BY table_name",
                String.class
        );
        assertThat(tables).containsExactlyInAnyOrder(
                "user_account",
                "role",
                "user_role",
                "role_permission",
                "role_data_scope",
                "audit_event",
                "critical_operation",
                "critical_review",
                "system_config"
        );

        List<String> roles = jdbcTemplate.queryForList(
                "SELECT CAST(role_code AS CHAR) FROM role ORDER BY id",
                String.class
        );
        assertThat(roles).containsExactlyInAnyOrder(
                "SYSTEM_ADMIN",
                "SECURITY_ADMIN",
                "AUDITOR",
                "PROGRAM_DIRECTOR",
                "TEACHER",
                "DATA_ANALYST"
        );

        List<String> auditorPermissions = jdbcTemplate.queryForList(
                "SELECT CAST(rp.permission_code AS CHAR) " +
                        "FROM role_permission rp JOIN role r ON rp.role_id = r.id " +
                        "WHERE r.role_code = 'AUDITOR'",
                String.class
        );
        assertThat(auditorPermissions).containsExactlyInAnyOrder("audit:read", "audit:export");

        List<String> sysAdminPermissions = jdbcTemplate.queryForList(
                "SELECT CAST(rp.permission_code AS CHAR) " +
                        "FROM role_permission rp JOIN role r ON rp.role_id = r.id " +
                        "WHERE r.role_code = 'SYSTEM_ADMIN'",
                String.class
        );
        assertThat(sysAdminPermissions).contains("model_config:read", "model_config:write");

        List<String> analystPermissions = jdbcTemplate.queryForList(
                "SELECT CAST(rp.permission_code AS CHAR) " +
                        "FROM role_permission rp JOIN role r ON rp.role_id = r.id " +
                        "WHERE r.role_code = 'DATA_ANALYST'",
                String.class
        );
        assertThat(analystPermissions).contains("model_config:read", "model_config:write");

        List<String> secAdminPermissions = jdbcTemplate.queryForList(
                "SELECT CAST(rp.permission_code AS CHAR) " +
                        "FROM role_permission rp JOIN role r ON rp.role_id = r.id " +
                        "WHERE r.role_code = 'SECURITY_ADMIN'",
                String.class
        );
        assertThat(secAdminPermissions).doesNotContain("model_config:write");

        Long totalDataScopes = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM role_data_scope",
                Long.class
        );
        assertThat(totalDataScopes).isNotNull().isGreaterThanOrEqualTo(6L);

        List<Map<String, Object>> configRows = jdbcTemplate.queryForList(
                "SELECT CAST(config_key AS CHAR) AS k, config_value AS v FROM system_config"
        );
        assertThat(configRows).hasSize(7);

        Map<String, String> configs = configRows.stream().collect(
                java.util.stream.Collectors.toMap(
                        r -> String.valueOf(r.get("k")),
                        r -> String.valueOf(r.get("v"))
                )
        );
        assertThat(configs.get("security.dual_review.required_reviewers")).isEqualTo("1");
        assertThat(configs.get("forecast.min_periods")).isEqualTo("3");
        assertThat(configs.get("forecast.default_model")).isEqualTo("LINEAR_TREND");
        assertThat(configs.get("forecast.alert.mom_change_threshold")).isEqualTo("0.20");
        assertThat(configs.get("program_adjustment.annual_min_items")).isEqualTo("4");

        JsonNode criticalOps = objectMapper.readTree(configs.get("security.dual_review.critical_operations"));
        assertThat(criticalOps.isArray()).isTrue();
        assertThat(criticalOps).hasSize(3);

        JsonNode deductionRules = objectMapper.readTree(configs.get("quality.score.deduction_rules"));
        assertThat(deductionRules.path("base").asInt()).isEqualTo(100);
        assertThat(deductionRules.path("missing_salary").asInt()).isEqualTo(10);
    }

    @Test
    void ac11ShouldEnforceForeignKeysAndAuditSourceDedupUniqueConstraint() {
        Long teacherRoleId = jdbcTemplate.queryForObject(
                "SELECT id FROM role WHERE role_code = 'TEACHER'",
                Long.class
        );
        assertThat(teacherRoleId).isNotNull();

        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO user_role (user_id, role_id, granted_at) VALUES (999999999, ?, NOW(6))",
                teacherRoleId
        )).isInstanceOf(DataIntegrityViolationException.class);

        byte[] accountKey = ("test_flyway_" + UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);
        jdbcTemplate.update(
                "INSERT INTO user_account (account_key, display_name, state_code, password_hash, credential_version) " +
                        "VALUES (?, 'Flyway Test User', 'ACTIVE', '$2a$10$placeholderhashvalueonlyfortest000000000000000000000', 1)",
                accountKey
        );
        Long userId = jdbcTemplate.queryForObject(
                "SELECT id FROM user_account WHERE account_key = ?",
                Long.class,
                accountKey
        );
        assertThat(userId).isNotNull();

        try {
            jdbcTemplate.update(
                    "INSERT INTO user_role (user_id, role_id, granted_at) VALUES (?, ?, NOW(6))",
                    userId,
                    teacherRoleId
            );

            assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM role WHERE id = ?", teacherRoleId))
                    .isInstanceOf(DataIntegrityViolationException.class);

            // Two local audit events with NULL source_service & source_event_id must be allowed
            jdbcTemplate.update(
                    "INSERT INTO audit_event (actor_id, event_type, target_ref, result_code, occurred_at, detail) " +
                            "VALUES (?, 'LOGIN', 'session-1', 'SUCCESS', NOW(6), 'local event 1')",
                    userId
            );
            jdbcTemplate.update(
                    "INSERT INTO audit_event (actor_id, event_type, target_ref, result_code, occurred_at, detail) " +
                            "VALUES (?, 'LOGIN', 'session-2', 'SUCCESS', NOW(6), 'local event 2')",
                    userId
            );

            byte[] sourceService = "data-service".getBytes(StandardCharsets.UTF_8);
            UUID uuid = UUID.randomUUID();
            byte[] sourceEventId = ByteBuffer.allocate(16)
                    .putLong(uuid.getMostSignificantBits())
                    .putLong(uuid.getLeastSignificantBits())
                    .array();

            jdbcTemplate.update(
                    "INSERT INTO audit_event (actor_id, event_type, target_ref, result_code, occurred_at, source_service, source_event_id) " +
                            "VALUES (?, 'MERGE_REVIEW', 'posting-1', 'SUCCESS', NOW(6), ?, ?)",
                    userId,
                    sourceService,
                    sourceEventId
            );

            assertThatThrownBy(() -> jdbcTemplate.update(
                    "INSERT INTO audit_event (actor_id, event_type, target_ref, result_code, occurred_at, source_service, source_event_id) " +
                            "VALUES (?, 'MERGE_REVIEW', 'posting-1', 'SUCCESS', NOW(6), ?, ?)",
                    userId,
                    sourceService,
                    sourceEventId
            )).isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbcTemplate.update("DELETE FROM audit_event WHERE actor_id = ?", userId);
            jdbcTemplate.update("DELETE FROM user_role WHERE user_id = ?", userId);
            jdbcTemplate.update("DELETE FROM user_account WHERE id = ?", userId);
        }
    }
}
