package io.github.chipsking.talentforecast.user;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.user.application.AuditService;
import io.github.chipsking.talentforecast.user.infrastructure.mq.RocketMqAuditEventConsumer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Implements: REQ-11, AC-11, D-07
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class UserAdminAndAuditIntegrationTest extends AbstractUserMysqlTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired(required = false)
    private AuditService auditService;

    @Value("${app.security.internal-token}")
    private String internalToken;

    @Test
    void ac11ShouldCreateQueryUsersEnforceThreeRoleSeparationAndEvictDisabledUser() {
        String sysAdminToken = createAccountAndLogin("sysadmin", "SYSTEM_ADMIN", "Pass#1234");
        String secAdminToken = createAccountAndLogin("secadmin", "SECURITY_ADMIN", "Pass#1234");

        Long teacherRoleId = findRoleId("TEACHER");
        Long sysAdminRoleId = findRoleId("SYSTEM_ADMIN");
        Long secAdminRoleId = findRoleId("SECURITY_ADMIN");
        Long auditorRoleId = findRoleId("AUDITOR");
        String newKey = "new_user_" + UUID.randomUUID().toString().substring(0, 8);

        // 1. SYSTEM_ADMIN creates user (201, never exposes passwordHash)
        ResponseEntity<JsonNode> createResp = exchangeJson("/api/v1/users", HttpMethod.POST, sysAdminToken, Map.of(
                "accountKey", newKey,
                "displayName", "李老师",
                "password", "Secret#2026",
                "roleIds", List.of(String.valueOf(teacherRoleId))
        ));
        assertThat(createResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode createdUser = createResp.getBody();
        assertThat(createdUser).isNotNull();
        assertThat(createdUser.path("accountKey").asText()).isEqualTo(newKey);
        assertThat(createdUser.has("passwordHash")).isFalse();
        String newUserId = createdUser.path("userId").asText();

        // 2. Duplicate accountKey -> 409
        ResponseEntity<JsonNode> dupResp = exchangeJson("/api/v1/users", HttpMethod.POST, sysAdminToken, Map.of(
                "accountKey", newKey,
                "displayName", "重名",
                "password", "Secret#2026",
                "roleIds", List.of(String.valueOf(teacherRoleId))
        ));
        assertThat(dupResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // 3. Conflicting three-role creation -> 409
        ResponseEntity<JsonNode> conflictRoleCreate = exchangeJson("/api/v1/users", HttpMethod.POST, sysAdminToken, Map.of(
                "accountKey", "bad_" + UUID.randomUUID().toString().substring(0, 6),
                "displayName", "越权冲突",
                "password", "Secret#2026",
                "roleIds", List.of(String.valueOf(sysAdminRoleId), String.valueOf(auditorRoleId))
        ));
        assertThat(conflictRoleCreate.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // 4. Query users list with cursor pagination
        ResponseEntity<JsonNode> listResp = restTemplate.exchange(
                "/api/v1/users?limit=20", HttpMethod.GET, new HttpEntity<>(bearer(sysAdminToken)), JsonNode.class);
        assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResp.getBody().path("items").toString()).contains(newKey);

        // 5. Log in as new user, then disable via SYSTEM_ADMIN -> old token must immediately return 401
        String newUserToken = login(newKey, "Secret#2026");
        ResponseEntity<JsonNode> meBeforeDisable = restTemplate.exchange(
                "/api/v1/auth/me", HttpMethod.GET, new HttpEntity<>(bearer(newUserToken)), JsonNode.class);
        assertThat(meBeforeDisable.getStatusCode()).isEqualTo(HttpStatus.OK);

        // SECURITY_ADMIN attempts three-role mutex on user roles -> 409
        ResponseEntity<JsonNode> conflictAssign = exchangeJson(
                "/api/v1/users/" + newUserId + "/roles", HttpMethod.PUT, secAdminToken,
                Map.of("roleIds", List.of(String.valueOf(secAdminRoleId), String.valueOf(auditorRoleId)))
        );
        assertThat(conflictAssign.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // SYSTEM_ADMIN initiates account disable -> 202 PENDING until independent reviewer approves
        ResponseEntity<JsonNode> disableResp = exchangeJson(
                "/api/v1/users/" + newUserId, HttpMethod.PUT, sysAdminToken,
                Map.of("stateCode", "DISABLED")
        );
        assertThat(disableResp.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(disableResp.getBody().path("stateCode").asText()).isEqualTo("PENDING");
        String disableOpId = disableResp.getBody().path("operationId").asText();

        ResponseEntity<JsonNode> meBeforeApprove = restTemplate.exchange(
                "/api/v1/auth/me", HttpMethod.GET, new HttpEntity<>(bearer(newUserToken)), JsonNode.class);
        assertThat(meBeforeApprove.getStatusCode()).isEqualTo(HttpStatus.OK);

        String reviewerToken = createAccountAndLogin("sysadmin_rev", "SYSTEM_ADMIN", "Pass#1234");
        ResponseEntity<JsonNode> approveResp = exchangeJson(
                "/api/v1/critical-operations/" + disableOpId + "/reviews", HttpMethod.POST, reviewerToken,
                Map.of("decision", "APPROVED", "reason", "离职停用复核通过")
        );
        assertThat(approveResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(approveResp.getBody().path("stateCode").asText()).isEqualTo("EXECUTED");

        ResponseEntity<JsonNode> meAfterDisable = restTemplate.exchange(
                "/api/v1/auth/me", HttpMethod.GET, new HttpEntity<>(bearer(newUserToken)), JsonNode.class);
        assertThat(meAfterDisable.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void ac11ShouldEnforcePermissionBoundariesAndAuditorReadOnly() {
        String auditorToken = createAccountAndLogin("auditor", "AUDITOR", "Pass#1234");
        String sysAdminToken = createAccountAndLogin("sysadmin2", "SYSTEM_ADMIN", "Pass#1234");
        String teacherToken = createAccountAndLogin("teacher2", "TEACHER", "Pass#1234");
        Long teacherRoleId = findRoleId("TEACHER");
        Long auditorRoleId = findRoleId("AUDITOR");

        // AUDITOR cannot write users, configs, roles, or access policy -> 403
        assertThat(exchangeJson("/api/v1/users", HttpMethod.POST, auditorToken, Map.of(
                "accountKey", "forbidden_create",
                "displayName", "X",
                "password", "Pass#1234",
                "roleIds", List.of(String.valueOf(teacherRoleId))
        )).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        assertThat(exchangeJson("/api/v1/system-configs/forecast.min_periods", HttpMethod.PUT, auditorToken,
                Map.of("configValue", "4")).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        assertThat(exchangeJson("/api/v1/roles/" + teacherRoleId + "/access-policy", HttpMethod.PUT, auditorToken,
                Map.of("permissionCodes", List.of("posting:read"), "dataScopes", List.of())).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);

        // Cannot grant write permissions to AUDITOR role -> 409
        ResponseEntity<JsonNode> badPolicy = exchangeJson(
                "/api/v1/roles/" + auditorRoleId + "/access-policy",
                HttpMethod.PUT,
                createAccountAndLogin("secadmin2", "SECURITY_ADMIN", "Pass#1234"),
                Map.of("permissionCodes", List.of("audit:read", "user:disable"), "dataScopes", List.of())
        );
        assertThat(badPolicy.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // SYSTEM_ADMIN and TEACHER cannot read/export audit logs -> 403
        assertThat(restTemplate.exchange(
                "/api/v1/audit-events", HttpMethod.GET, new HttpEntity<>(bearer(sysAdminToken)), JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        assertThat(restTemplate.exchange(
                "/api/v1/audit-events/export?format=csv", HttpMethod.GET, new HttpEntity<>(bearer(teacherToken)), String.class
        ).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void ac11ShouldReadAndUpdateSystemConfigsWithAudit() {
        String sysAdminToken = createAccountAndLogin("sysadmin3", "SYSTEM_ADMIN", "Pass#1234");

        ResponseEntity<JsonNode> listResp = restTemplate.exchange(
                "/api/v1/system-configs", HttpMethod.GET, new HttpEntity<>(bearer(sysAdminToken)), JsonNode.class);
        assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResp.getBody().isArray()).isTrue();
        assertThat(listResp.getBody().size()).isGreaterThanOrEqualTo(7);

        try {
            ResponseEntity<JsonNode> updateResp = exchangeJson(
                    "/api/v1/system-configs/forecast.min_periods",
                    HttpMethod.PUT,
                    sysAdminToken,
                    Map.of("configValue", "4", "description", "临时调整为4个月")
            );
            assertThat(updateResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(updateResp.getBody().path("configValue").asText()).isEqualTo("4");

            ResponseEntity<JsonNode> missingResp = exchangeJson(
                    "/api/v1/system-configs/nonexistent.key",
                    HttpMethod.PUT,
                    sysAdminToken,
                    Map.of("configValue", "1")
            );
            assertThat(missingResp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        } finally {
            exchangeJson("/api/v1/system-configs/forecast.min_periods", HttpMethod.PUT, sysAdminToken,
                    Map.of("configValue", "3"));
        }
    }

    @Test
    void ac11ShouldQueryAndExportAuditEventsInCsvAndJson() {
        String auditorToken = createAccountAndLogin("auditor2", "AUDITOR", "Pass#1234");

        ResponseEntity<JsonNode> queryResp = restTemplate.exchange(
                "/api/v1/audit-events?eventType=LOGIN&limit=10",
                HttpMethod.GET,
                new HttpEntity<>(bearer(auditorToken)),
                JsonNode.class
        );
        assertThat(queryResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(queryResp.getBody().path("items").isArray()).isTrue();
        assertThat(queryResp.getBody().path("items").size()).isGreaterThanOrEqualTo(1);

        ResponseEntity<String> csvResp = restTemplate.exchange(
                "/api/v1/audit-events/export?format=csv",
                HttpMethod.GET,
                new HttpEntity<>(bearer(auditorToken)),
                String.class
        );
        assertThat(csvResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(csvResp.getBody()).contains("eventId", "eventType", "resultCode");

        ResponseEntity<String> jsonResp = restTemplate.exchange(
                "/api/v1/audit-events/export?format=json",
                HttpMethod.GET,
                new HttpEntity<>(bearer(auditorToken)),
                String.class
        );
        assertThat(jsonResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(jsonResp.getBody()).startsWith("[");

        ResponseEntity<JsonNode> badFormat = restTemplate.exchange(
                "/api/v1/audit-events/export?format=xml",
                HttpMethod.GET,
                new HttpEntity<>(bearer(auditorToken)),
                JsonNode.class
        );
        assertThat(badFormat.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void ac11ShouldDeduplicateCrossServiceAuditViaInternalApiAndRocketMqConsumer() throws Exception {
        // 1. Missing or invalid X-Internal-Token rejected
        HttpHeaders badHeaders = new HttpHeaders();
        badHeaders.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<JsonNode> unauthInternal = restTemplate.exchange(
                "/internal/v1/audit-events",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("sourceService", "data-service", "sourceEventId", UUID.randomUUID().toString(),
                        "eventType", "POSTING_MERGE", "resultCode", "SUCCESS"), badHeaders),
                JsonNode.class
        );
        assertThat(unauthInternal.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // 2. Duplicate delivery over internal HTTP fallback deduplicates cleanly
        String eventId1 = UUID.randomUUID().toString();
        HttpHeaders internalHeaders = new HttpHeaders();
        internalHeaders.setContentType(MediaType.APPLICATION_JSON);
        internalHeaders.set("X-Internal-Token", internalToken);
        Map<String, Object> payload = Map.of(
                "sourceService", "data-service",
                "sourceEventId", eventId1,
                "eventType", "POSTING_MERGE",
                "targetRef", "posting:888",
                "resultCode", "SUCCESS",
                "occurredAt", "2026-12-01T10:00:00+08:00",
                "detail", "归并复核留证"
        );
        ResponseEntity<Void> first = restTemplate.exchange(
                "/internal/v1/audit-events", HttpMethod.POST, new HttpEntity<>(payload, internalHeaders), Void.class);
        ResponseEntity<Void> second = restTemplate.exchange(
                "/internal/v1/audit-events", HttpMethod.POST, new HttpEntity<>(payload, internalHeaders), Void.class);
        assertThat(first.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(second.getStatusCode().is2xxSuccessful()).isTrue();

        // 3. Duplicate delivery via RocketMqAuditEventConsumer deduplicates cleanly
        assertThat(auditService).isNotNull();
        RocketMqAuditEventConsumer consumer = new RocketMqAuditEventConsumer(auditService, objectMapper);
        String mqEventId = UUID.randomUUID().toString();
        String mqMessage = objectMapper.writeValueAsString(Map.of(
                "sourceService", "curriculum-service",
                "sourceEventId", mqEventId,
                "eventType", "COURSE_REVIEW",
                "targetRef", "submission:77",
                "resultCode", "APPROVED",
                "occurredAt", "2026-12-01T10:05:00+08:00",
                "detail", "课程更新审批"
        ));
        consumer.onMessage(mqMessage);
        consumer.onMessage(mqMessage);

        Integer countHttp = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE source_service = 'data-service' AND target_ref = 'posting:888'",
                Integer.class
        );
        Integer countMq = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE source_service = 'curriculum-service' AND target_ref = 'submission:77'",
                Integer.class
        );
        assertThat(countHttp).isEqualTo(1);
        assertThat(countMq).isEqualTo(1);
    }

    private String createAccountAndLogin(String prefix, String roleCode, String password) {
        String key = prefix + "_" + UUID.randomUUID().toString().substring(0, 8);
        jdbcTemplate.update(
                "INSERT INTO user_account (account_key, display_name, state_code, password_hash, credential_version) " +
                        "VALUES (?, ?, 'ACTIVE', ?, 1)",
                key.getBytes(StandardCharsets.UTF_8),
                prefix,
                passwordEncoder.encode(password)
        );
        Long uid = jdbcTemplate.queryForObject(
                "SELECT id FROM user_account WHERE account_key = ?",
                Long.class,
                key.getBytes(StandardCharsets.UTF_8)
        );
        Long roleId = findRoleId(roleCode);
        jdbcTemplate.update("INSERT INTO user_role (user_id, role_id, granted_at) VALUES (?, ?, NOW(6))", uid, roleId);
        return login(key, password);
    }

    private Long findRoleId(String roleCode) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM role WHERE role_code = ?",
                Long.class,
                roleCode.getBytes(StandardCharsets.UTF_8)
        );
    }

    private String login(String accountKey, String password) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<JsonNode> resp = restTemplate.exchange(
                "/api/v1/auth/login",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("accountKey", accountKey, "password", password), headers),
                JsonNode.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        return resp.getBody().path("accessToken").asText();
    }

    private ResponseEntity<JsonNode> exchangeJson(String url, HttpMethod method, String token, Map<String, Object> body) {
        HttpHeaders headers = bearer(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange(url, method, new HttpEntity<>(body, headers), JsonNode.class);
    }

    private static HttpHeaders bearer(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return headers;
    }
}
