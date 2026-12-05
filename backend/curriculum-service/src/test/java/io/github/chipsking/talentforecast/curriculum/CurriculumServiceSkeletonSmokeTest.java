package io.github.chipsking.talentforecast.curriculum;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class CurriculumServiceSkeletonSmokeTest extends AbstractCurriculumMysqlTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TestAuthSupport authSupport;

    @Value("${app.security.jwt-secret}")
    private String jwtSecret;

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
    void missingEndpointShouldReturn401UnauthenticatedAnd404WhenAuthenticated() {
        ResponseEntity<JsonNode> unauth = restTemplate.getForEntity("/api/v1/__nonexistent_smoke__", JsonNode.class);
        assertThat(unauth.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unauth.getBody()).isNotNull();
        assertThat(unauth.getBody().path("errorCode").asText()).isEqualTo("UNAUTHORIZED");

        HttpHeaders headers = authSupport.bearerHeaders(jwtSecret, 9001L, List.of("TEACHER"), List.of("curriculum:read"));
        ResponseEntity<JsonNode> resp = restTemplate.exchange(
                "/api/v1/__nonexistent_smoke__", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        JsonNode body = resp.getBody();
        assertThat(body).isNotNull();
        assertThat(body.path("errorCode").asText()).isNotBlank();
        assertThat(body.path("message").asText()).isNotBlank();
        assertThat(body.path("requestId").asText()).isNotBlank();
        assertThat(body.path("requestId").asText()).isEqualTo(resp.getHeaders().getFirst("X-Request-Id"));
    }
}
