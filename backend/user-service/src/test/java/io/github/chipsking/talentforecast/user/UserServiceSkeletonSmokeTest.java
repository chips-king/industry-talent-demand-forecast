package io.github.chipsking.talentforecast.user;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.chipsking.talentforecast.user.domain.AuthSession;
import io.github.chipsking.talentforecast.user.domain.JwtTokenCodec;
import io.github.chipsking.talentforecast.user.infrastructure.redis.RedisSessionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class UserServiceSkeletonSmokeTest extends AbstractUserMysqlTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JwtTokenCodec jwtTokenCodec;

    @Autowired
    private RedisSessionRepository sessionRepository;

    @Test
    void healthEndpointShouldReturnUpAndGenerateRequestId() {
        ResponseEntity<JsonNode> resp = restTemplate.getForEntity("/actuator/health", JsonNode.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().path("status").asText()).isEqualTo("UP");
        assertThat(resp.getHeaders().getFirst("X-Request-Id")).isNotBlank();
    }

    @Test
    void healthEndpointShouldEchoIncomingRequestId() {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Request-Id", "req-smoke-001");
        ResponseEntity<JsonNode> resp = restTemplate.exchange(
                "/actuator/health", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getHeaders().getFirst("X-Request-Id")).isEqualTo("req-smoke-001");
    }

    @Test
    void missingOrUnauthenticatedEndpointShouldReturnStructuredErrorView() {
        ResponseEntity<JsonNode> unauthResp = restTemplate.getForEntity("/api/v1/__nonexistent_smoke__", JsonNode.class);
        assertThat(unauthResp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unauthResp.getBody()).isNotNull();
        assertThat(unauthResp.getBody().path("errorCode").asText()).isNotBlank();
        assertThat(unauthResp.getBody().path("requestId").asText()).isEqualTo(unauthResp.getHeaders().getFirst("X-Request-Id"));

        String sid = "smoke-sid-404";
        JwtTokenCodec.IssuedToken issued = jwtTokenCodec.issue(999L, sid, 1L);
        sessionRepository.save(
                new AuthSession(sid, 999L, "smoke", "Smoke User", 1L, List.of(), List.of(), List.of(), Instant.now().plusSeconds(60)),
                60
        );
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(issued.token());
            ResponseEntity<JsonNode> resp = restTemplate.exchange(
                    "/api/v1/__nonexistent_smoke__", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            JsonNode body = resp.getBody();
            assertThat(body).isNotNull();
            assertThat(body.path("errorCode").asText()).isNotBlank();
            assertThat(body.path("message").asText()).isNotBlank();
            assertThat(body.path("requestId").asText()).isNotBlank();
            assertThat(body.path("requestId").asText()).isEqualTo(resp.getHeaders().getFirst("X-Request-Id"));
        } finally {
            sessionRepository.deleteSession(sid, 999L);
        }
    }
}
