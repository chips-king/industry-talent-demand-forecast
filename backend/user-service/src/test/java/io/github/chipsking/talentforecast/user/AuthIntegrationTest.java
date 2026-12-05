package io.github.chipsking.talentforecast.user;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Implements: REQ-11, AC-11, D-04
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AuthIntegrationTest extends AbstractUserMysqlTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private String accountKey;
    private Long userId;

    @BeforeEach
    void setUpUser() {
        accountKey = "teacher_" + UUID.randomUUID().toString().substring(0, 8);
        String hash = passwordEncoder.encode("InitPass#2026");
        jdbcTemplate.update(
                "INSERT INTO user_account (account_key, display_name, state_code, password_hash, credential_version) " +
                        "VALUES (?, '张老师', 'ACTIVE', ?, 1)",
                accountKey.getBytes(StandardCharsets.UTF_8),
                hash
        );
        userId = jdbcTemplate.queryForObject(
                "SELECT id FROM user_account WHERE account_key = ?",
                Long.class,
                accountKey.getBytes(StandardCharsets.UTF_8)
        );
        Long teacherRoleId = jdbcTemplate.queryForObject(
                "SELECT id FROM role WHERE role_code = 'TEACHER'",
                Long.class
        );
        jdbcTemplate.update(
                "INSERT INTO user_role (user_id, role_id, granted_at) VALUES (?, ?, NOW(6))",
                userId,
                teacherRoleId
        );
    }

    @ParameterizedTest
    @CsvSource({
            "EXISTING,WrongPass#1,false",
            "DISABLED,InitPass#2026,false",
            "NON_EXISTENT,InitPass#2026,true"
    })
    void ac11FailedLoginShouldReturn401ErrorViewAndWriteAuditEvent(String mode, String password, boolean unknownUser) {
        String targetAccount = unknownUser ? "unknown_" + UUID.randomUUID() : accountKey;
        if ("DISABLED".equals(mode)) {
            jdbcTemplate.update("UPDATE user_account SET state_code = 'DISABLED' WHERE id = ?", userId);
        }

        ResponseEntity<JsonNode> resp = postJson("/api/v1/auth/login", Map.of(
                "accountKey", targetAccount,
                "password", password
        ), null);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        JsonNode body = resp.getBody();
        assertThat(body).isNotNull();
        assertThat(body.path("errorCode").asText()).isNotBlank();
        assertThat(body.path("requestId").asText()).isNotBlank();

        Integer failAuditCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE event_type = 'LOGIN' AND result_code = 'FAILURE' AND target_ref = ?",
                Integer.class,
                "account:" + targetAccount
        );
        assertThat(failAuditCount).isNotNull().isEqualTo(1);
    }

    @Test
    void ac11LoginLogoutMeFlowShouldManageRedisSessionAndWriteAudit() {
        ResponseEntity<JsonNode> loginResp = postJson("/api/v1/auth/login", Map.of(
                "accountKey", accountKey,
                "password", "InitPass#2026"
        ), null);

        assertThat(loginResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode session = loginResp.getBody();
        assertThat(session).isNotNull();
        assertThat(session.path("userId").asText()).isEqualTo(String.valueOf(userId));
        assertThat(session.path("accountKey").asText()).isEqualTo(accountKey);
        assertThat(session.path("displayName").asText()).isEqualTo("张老师");
        assertThat(session.has("passwordHash")).isFalse();
        assertThat(session.path("roleCodes").toString()).contains("TEACHER");
        assertThat(session.path("permissionCodes").toString()).contains("course:read");
        String token = session.path("accessToken").asText();
        assertThat(token).isNotBlank();
        assertThat(token.split("\\.")).hasSize(3);

        Integer successLoginAudits = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE actor_id = ? AND event_type = 'LOGIN' AND result_code = 'SUCCESS'",
                Integer.class,
                userId
        );
        assertThat(successLoginAudits).isEqualTo(1);

        ResponseEntity<JsonNode> meResp = getWithBearer("/api/v1/auth/me", token);
        assertThat(meResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(meResp.getBody()).isNotNull();
        assertThat(meResp.getBody().path("userId").asText()).isEqualTo(String.valueOf(userId));

        ResponseEntity<Void> logoutResp = postEmptyWithBearer("/api/v1/auth/logout", token);
        assertThat(logoutResp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        ResponseEntity<JsonNode> meAfterLogout = getWithBearer("/api/v1/auth/me", token);
        assertThat(meAfterLogout.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        Integer logoutAudits = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE actor_id = ? AND event_type = 'LOGOUT' AND result_code = 'SUCCESS'",
                Integer.class,
                userId
        );
        assertThat(logoutAudits).isEqualTo(1);
    }

    @Test
    void ac11ChangePasswordShouldIncrementCredentialVersionAndRevokeOldJwtImmediately() {
        ResponseEntity<JsonNode> loginResp = postJson("/api/v1/auth/login", Map.of(
                "accountKey", accountKey,
                "password", "InitPass#2026"
        ), null);
        assertThat(loginResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        String oldToken = loginResp.getBody().path("accessToken").asText();

        ResponseEntity<Void> changeResp = restTemplate.exchange(
                "/api/v1/auth/change-password",
                HttpMethod.POST,
                new HttpEntity<>(
                        Map.of("oldPassword", "InitPass#2026", "newPassword", "NewPass#2026"),
                        bearerHeaders(oldToken)
                ),
                Void.class
        );
        assertThat(changeResp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        Long version = jdbcTemplate.queryForObject(
                "SELECT credential_version FROM user_account WHERE id = ?",
                Long.class,
                userId
        );
        assertThat(version).isEqualTo(2L);

        ResponseEntity<JsonNode> oldTokenMe = getWithBearer("/api/v1/auth/me", oldToken);
        assertThat(oldTokenMe.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        ResponseEntity<JsonNode> oldPassLogin = postJson("/api/v1/auth/login", Map.of(
                "accountKey", accountKey,
                "password", "InitPass#2026"
        ), null);
        assertThat(oldPassLogin.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        ResponseEntity<JsonNode> newPassLogin = postJson("/api/v1/auth/login", Map.of(
                "accountKey", accountKey,
                "password", "NewPass#2026"
        ), null);
        assertThat(newPassLogin.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(redisTemplate.keys("auth:session:*")).isNotEmpty();
    }

    private ResponseEntity<JsonNode> postJson(String url, Map<String, Object> body, String token) {
        HttpHeaders headers = token != null ? bearerHeaders(token) : new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange(url, HttpMethod.POST, new HttpEntity<>(body, headers), JsonNode.class);
    }

    private ResponseEntity<JsonNode> getWithBearer(String url, String token) {
        return restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(bearerHeaders(token)), JsonNode.class);
    }

    private ResponseEntity<Void> postEmptyWithBearer(String url, String token) {
        return restTemplate.exchange(url, HttpMethod.POST, new HttpEntity<>(bearerHeaders(token)), Void.class);
    }

    private HttpHeaders bearerHeaders(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }
}
