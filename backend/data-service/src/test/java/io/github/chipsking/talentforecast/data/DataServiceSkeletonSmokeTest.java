package io.github.chipsking.talentforecast.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.interfaces.web.JobView;
import io.github.chipsking.talentforecast.data.interfaces.web.PageView;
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

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class DataServiceSkeletonSmokeTest extends AbstractDataMysqlTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private TestAuthSupport testAuthSupport;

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
    void missingEndpointShouldReturnStructuredErrorView() {
        ResponseEntity<JsonNode> unauthResp = restTemplate.getForEntity("/api/v1/__nonexistent_smoke__", JsonNode.class);
        assertThat(unauthResp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unauthResp.getBody()).isNotNull();
        assertThat(unauthResp.getBody().path("requestId").asText()).isEqualTo(unauthResp.getHeaders().getFirst("X-Request-Id"));

        HttpHeaders headers = testAuthSupport.bearerHeaders(jwtSecret, 801L, List.of("DATA_ANALYST"), List.of("data_source:read"));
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

    @Test
    void jobViewAndPageViewShouldSerializeContractFields() throws Exception {
        JobView job = new JobView(
                "1001",
                "RUNNING",
                new JobView.Progress(500, 120, 3),
                OffsetDateTime.of(2026, 12, 1, 10, 0, 0, 0, ZoneOffset.ofHours(8)),
                OffsetDateTime.of(2026, 12, 1, 10, 0, 1, 0, ZoneOffset.ofHours(8)),
                null,
                null,
                "processing",
                "req-1001"
        );
        JsonNode jobJson = objectMapper.readTree(objectMapper.writeValueAsString(job));
        assertThat(jobJson.path("jobId").asText()).isEqualTo("1001");
        assertThat(jobJson.path("status").asText()).isEqualTo("RUNNING");
        assertThat(jobJson.path("progress").path("totalCount").asInt()).isEqualTo(500);
        assertThat(jobJson.path("progress").path("processedCount").asInt()).isEqualTo(120);
        assertThat(jobJson.path("progress").path("failedCount").asInt()).isEqualTo(3);
        assertThat(jobJson.has("acceptedAt")).isTrue();
        assertThat(jobJson.has("startedAt")).isTrue();
        assertThat(jobJson.has("finishedAt")).isTrue();
        assertThat(jobJson.has("failureCode")).isTrue();
        assertThat(jobJson.path("message").asText()).isEqualTo("processing");
        assertThat(jobJson.path("requestId").asText()).isEqualTo("req-1001");

        PageView<String> page = new PageView<>(List.of("a", "b"), "cursor-2", 10L);
        JsonNode pageJson = objectMapper.readTree(objectMapper.writeValueAsString(page));
        assertThat(pageJson.path("items")).hasSize(2);
        assertThat(pageJson.path("nextCursor").asText()).isEqualTo("cursor-2");
        assertThat(pageJson.path("total").asLong()).isEqualTo(10L);
    }
}
