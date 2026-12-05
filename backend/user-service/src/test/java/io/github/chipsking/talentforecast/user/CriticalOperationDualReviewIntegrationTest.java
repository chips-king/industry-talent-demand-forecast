package io.github.chipsking.talentforecast.user;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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

// Implements: REQ-11, AC-11
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class CriticalOperationDualReviewIntegrationTest extends AbstractUserMysqlTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void ac11ShouldEnforceDualReviewNoSelfReviewAndAtomicExecution() {
        String sysAdmin1 = createAccountAndLogin("sys_op_1", "SYSTEM_ADMIN", "Pass#1234");
        String sysAdmin2 = createAccountAndLogin("sys_op_2", "SYSTEM_ADMIN", "Pass#1234");
        String secAdmin1 = createAccountAndLogin("sec_op_1", "SECURITY_ADMIN", "Pass#1234");
        String secAdmin2 = createAccountAndLogin("sec_op_2", "SECURITY_ADMIN", "Pass#1234");
        String secAdmin3 = createAccountAndLogin("sec_op_3", "SECURITY_ADMIN", "Pass#1234");
        String targetToken = createAccountAndLogin("dual_target", "TEACHER", "Pass#1234");

        Long targetUserId = jdbcTemplate.queryForObject(
                "SELECT id FROM user_account WHERE account_key LIKE 'dual_target_%' ORDER BY id DESC LIMIT 1",
                Long.class
        );
        Long teacherRoleId = findRoleId("TEACHER");
        Long directorRoleId = findRoleId("PROGRAM_DIRECTOR");
        String auditorToken = createAccountAndLogin("aud_op_1", "AUDITOR", "Pass#1234");
        String teacherToken = createAccountAndLogin("tea_op_1", "TEACHER", "Pass#1234");

        // 1. Account disable initiates 202 PENDING; user remains ACTIVE until independent review passes
        ResponseEntity<JsonNode> disableInit = exchangeJson(
                "/api/v1/users/" + targetUserId,
                HttpMethod.PUT,
                sysAdmin1,
                Map.of("stateCode", "DISABLED")
        );
        assertThat(disableInit.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(disableInit.getBody().path("operationType").asText()).isEqualTo("ACCOUNT_DISABLE");
        assertThat(disableInit.getBody().path("stateCode").asText()).isEqualTo("PENDING");
        String opDisableId = disableInit.getBody().path("operationId").asText();

        assertThat(restTemplate.exchange(
                "/api/v1/auth/me", HttpMethod.GET, new HttpEntity<>(bearer(targetToken)), JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.OK);

        // 2. Self-review forbidden -> 403; AUDITOR and TEACHER also forbidden -> 403
        ResponseEntity<JsonNode> selfReview = exchangeJson(
                "/api/v1/critical-operations/" + opDisableId + "/reviews",
                HttpMethod.POST,
                sysAdmin1,
                Map.of("decision", "APPROVED", "reason", "自我审批尝试")
        );
        assertThat(selfReview.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(restTemplate.exchange(
                "/api/v1/critical-operations", HttpMethod.GET, new HttpEntity<>(bearer(auditorToken)), JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(exchangeJson(
                "/api/v1/critical-operations/" + opDisableId + "/reviews",
                HttpMethod.POST,
                teacherToken,
                Map.of("decision", "APPROVED", "reason", "越权审批")
        ).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // 3. Independent reviewer approves -> EXECUTED + token immediately invalidated (401)
        ResponseEntity<JsonNode> independentApprove = exchangeJson(
                "/api/v1/critical-operations/" + opDisableId + "/reviews",
                HttpMethod.POST,
                sysAdmin2,
                Map.of("decision", "APPROVED", "reason", "独立复核确认停用")
        );
        assertThat(independentApprove.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(independentApprove.getBody().path("stateCode").asText()).isEqualTo("EXECUTED");
        assertThat(independentApprove.getBody().path("approvedReviewers").asInt()).isEqualTo(1);
        assertThat(restTemplate.exchange(
                "/api/v1/auth/me", HttpMethod.GET, new HttpEntity<>(bearer(targetToken)), JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // 4. Repeat review on already resolved operation -> 409
        ResponseEntity<JsonNode> repeatReview = exchangeJson(
                "/api/v1/critical-operations/" + opDisableId + "/reviews",
                HttpMethod.POST,
                sysAdmin2,
                Map.of("decision", "APPROVED", "reason", "重复提交")
        );
        assertThat(repeatReview.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // 5. Configure required_reviewers = 2 -> Role assignment requires 2 distinct independent reviewers
        try {
            exchangeJson("/api/v1/system-configs/security.dual_review.required_reviewers", HttpMethod.PUT, sysAdmin1,
                    Map.of("configValue", "2"));

            ResponseEntity<JsonNode> roleInit = exchangeJson(
                    "/api/v1/users/" + targetUserId + "/roles",
                    HttpMethod.PUT,
                    secAdmin1,
                    Map.of("roleIds", List.of(String.valueOf(directorRoleId)))
            );
            assertThat(roleInit.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
            String opRoleId = roleInit.getBody().path("operationId").asText();
            assertThat(roleInit.getBody().path("requiredReviewers").asInt()).isEqualTo(2);

            // First independent approval -> still PENDING, roles unchanged
            ResponseEntity<JsonNode> firstApproval = exchangeJson(
                    "/api/v1/critical-operations/" + opRoleId + "/reviews",
                    HttpMethod.POST,
                    secAdmin2,
                    Map.of("decision", "APPROVED", "reason", "第一复核人通过")
            );
            assertThat(firstApproval.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            assertThat(firstApproval.getBody().path("stateCode").asText()).isEqualTo("PENDING");
            assertThat(firstApproval.getBody().path("approvedReviewers").asInt()).isEqualTo(1);

            // Duplicate approval by same reviewer -> 409
            assertThat(exchangeJson(
                    "/api/v1/critical-operations/" + opRoleId + "/reviews",
                    HttpMethod.POST,
                    secAdmin2,
                    Map.of("decision", "APPROVED", "reason", "同一人再审")
            ).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

            // Second independent approval -> EXECUTED & role changed to PROGRAM_LEADER
            ResponseEntity<JsonNode> secondApproval = exchangeJson(
                    "/api/v1/critical-operations/" + opRoleId + "/reviews",
                    HttpMethod.POST,
                    secAdmin3,
                    Map.of("decision", "APPROVED", "reason", "第二复核人通过")
            );
            assertThat(secondApproval.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            assertThat(secondApproval.getBody().path("stateCode").asText()).isEqualTo("EXECUTED");
            assertThat(secondApproval.getBody().path("approvedReviewers").asInt()).isEqualTo(2);

            ResponseEntity<JsonNode> updatedUser = restTemplate.exchange(
                    "/api/v1/users/" + targetUserId, HttpMethod.GET, new HttpEntity<>(bearer(sysAdmin1)), JsonNode.class);
            assertThat(updatedUser.getBody().path("roleCodes").toString()).contains("PROGRAM_DIRECTOR");

            // 6. Rejection keeps original access policy untouched
            ResponseEntity<JsonNode> policyInit = exchangeJson(
                    "/api/v1/roles/" + teacherRoleId + "/access-policy",
                    HttpMethod.PUT,
                    secAdmin1,
                    Map.of("permissionCodes", List.of("curriculum:read"), "dataScopes", List.of())
            );
            assertThat(policyInit.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
            String opPolicyId = policyInit.getBody().path("operationId").asText();

            ResponseEntity<JsonNode> rejectResp = exchangeJson(
                    "/api/v1/critical-operations/" + opPolicyId + "/reviews",
                    HttpMethod.POST,
                    secAdmin2,
                    Map.of("decision", "REJECTED", "reason", "拒绝收窄教师权限")
            );
            assertThat(rejectResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            assertThat(rejectResp.getBody().path("stateCode").asText()).isEqualTo("REJECTED");
            assertThat(rejectResp.getBody().path("resolvedAt").asText()).isNotBlank();

            Integer teacherPermCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM role_permission WHERE role_id = ?",
                    Integer.class,
                    teacherRoleId
            );
            assertThat(teacherPermCount).isGreaterThan(1);

            // 7. Malformed required_reviewers fails fast (500 INVALID_SYSTEM_CONFIG) instead of silently defaulting
            exchangeJson("/api/v1/system-configs/security.dual_review.required_reviewers", HttpMethod.PUT, sysAdmin1,
                    Map.of("configValue", "not_a_number"));
            ResponseEntity<JsonNode> badCfgList = restTemplate.exchange(
                    "/api/v1/critical-operations", HttpMethod.GET, new HttpEntity<>(bearer(sysAdmin1)), JsonNode.class);
            assertThat(badCfgList.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
            assertThat(badCfgList.getBody().path("errorCode").asText()).isEqualTo("INVALID_SYSTEM_CONFIG");
            exchangeJson("/api/v1/system-configs/security.dual_review.required_reviewers", HttpMethod.PUT, sysAdmin1,
                    Map.of("configValue", "1"));

            // 8. Dynamic security.dual_review.critical_operations excludes ROLE_ASSIGNMENT -> direct 200 execution
            exchangeJson("/api/v1/system-configs/security.dual_review.critical_operations", HttpMethod.PUT, sysAdmin1,
                    Map.of("configValue", "[\"ACCOUNT_DISABLE\"]"));
            ResponseEntity<JsonNode> directAssign = exchangeJson(
                    "/api/v1/users/" + targetUserId + "/roles",
                    HttpMethod.PUT,
                    secAdmin1,
                    Map.of("roleIds", List.of(String.valueOf(teacherRoleId)))
            );
            assertThat(directAssign.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(directAssign.getBody().path("roleCodes").toString()).contains("TEACHER");
        } finally {
            exchangeJson("/api/v1/system-configs/security.dual_review.required_reviewers", HttpMethod.PUT, sysAdmin1,
                    Map.of("configValue", "1"));
            exchangeJson("/api/v1/system-configs/security.dual_review.critical_operations", HttpMethod.PUT, sysAdmin1,
                    Map.of("configValue", "[\"ACCOUNT_DISABLE\",\"ROLE_ASSIGNMENT\",\"ACCESS_POLICY_UPDATE\"]"));
        }
    }

    @Test
    void ac11ShouldPreserveDataScopesWhenDualReviewedAccessPolicyOmitsDataScopes() {
        String secAdmin1 = createAccountAndLogin("secscope1", "SECURITY_ADMIN", "SecPass!234");
        String secAdmin2 = createAccountAndLogin("secscope2", "SECURITY_ADMIN", "SecPass!234");
        String customRoleCode = "TEMP_SCOPE_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        jdbcTemplate.update(
                "INSERT INTO role (role_code, role_name) VALUES (?, ?)",
                customRoleCode,
                "临时数据范围测试角色"
        );
        Long customRoleId = findRoleId(customRoleCode);
        try {
            jdbcTemplate.update(
                    "INSERT INTO role_permission (role_id, permission_code) VALUES (?, ?)",
                    customRoleId,
                    "posting:read".getBytes(StandardCharsets.UTF_8)
            );
            jdbcTemplate.update(
                    "INSERT INTO role_data_scope (role_id, scope_type, scope_key) VALUES (?, ?, ?)",
                    customRoleId,
                    "REGION_GROUP",
                    "YRD_IT_SERVICE".getBytes(StandardCharsets.UTF_8)
            );

            // Only update permissionCodes; omit dataScopes (null)
            ResponseEntity<JsonNode> initResp = exchangeJson(
                    "/api/v1/roles/" + customRoleId + "/access-policy",
                    HttpMethod.PUT,
                    secAdmin1,
                    Map.of("permissionCodes", List.of("posting:read", "skill:read"))
            );
            assertThat(initResp.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
            String opId = initResp.getBody().path("operationId").asText();

            ResponseEntity<JsonNode> approveResp = exchangeJson(
                    "/api/v1/critical-operations/" + opId + "/reviews",
                    HttpMethod.POST,
                    secAdmin2,
                    Map.of("decision", "APPROVED", "reason", "仅调整功能权限")
            );
            assertThat(approveResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            assertThat(approveResp.getBody().path("stateCode").asText()).isEqualTo("EXECUTED");

            Integer permCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM role_permission WHERE role_id = ?",
                    Integer.class,
                    customRoleId
            );
            assertThat(permCount).isEqualTo(2);

            Integer scopeCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM role_data_scope WHERE role_id = ? AND scope_type = 'REGION_GROUP'",
                    Integer.class,
                    customRoleId
            );
            assertThat(scopeCount).isEqualTo(1);
        } finally {
            jdbcTemplate.update("DELETE FROM role_data_scope WHERE role_id = ?", customRoleId);
            jdbcTemplate.update("DELETE FROM role_permission WHERE role_id = ?", customRoleId);
            jdbcTemplate.update("DELETE FROM role WHERE id = ?", customRoleId);
        }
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
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<JsonNode> resp = restTemplate.exchange(
                "/api/v1/auth/login",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("accountKey", key, "password", password), headers),
                JsonNode.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        return resp.getBody().path("accessToken").asText();
    }

    private Long findRoleId(String roleCode) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM role WHERE role_code = ?",
                Long.class,
                roleCode.getBytes(StandardCharsets.UTF_8)
        );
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
