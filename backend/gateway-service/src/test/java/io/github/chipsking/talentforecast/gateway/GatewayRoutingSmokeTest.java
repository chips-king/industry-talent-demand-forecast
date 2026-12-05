package io.github.chipsking.talentforecast.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GatewayRoutingSmokeTest extends AbstractGatewayRedisTest {

    private static HttpServer mockServer;

    @DynamicPropertySource
    static void registerRoutes(DynamicPropertyRegistry registry) throws IOException {
        if (mockServer == null) {
            mockServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            mockServer.createContext("/", exchange -> {
                String reqId = exchange.getRequestHeaders().getFirst("X-Request-Id");
                String path = exchange.getRequestURI().getPath();
                String payload = String.format("{\"service\":\"mock\",\"path\":\"%s\",\"receivedRequestId\":\"%s\"}",
                        path, reqId == null ? "" : reqId);
                byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                if (reqId != null) {
                    exchange.getResponseHeaders().add("X-Request-Id", reqId);
                }
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            });
            mockServer.start();
        }
        String baseUri = "http://127.0.0.1:" + mockServer.getAddress().getPort();
        registry.add("app.routes.user-uri", () -> baseUri);
        registry.add("app.routes.data-uri", () -> baseUri);
        registry.add("app.routes.ai-uri", () -> baseUri);
        registry.add("app.routes.curriculum-uri", () -> baseUri);
    }

    @AfterAll
    static void stopMockServer() {
        if (mockServer != null) {
            mockServer.stop(0);
            mockServer = null;
        }
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${app.security.jwt-secret}")
    private String jwtSecret;

    @Test
    void gatewayHealthShouldReturnUpAndGenerateRequestId() {
        ResponseEntity<JsonNode> resp = restTemplate.getForEntity("/actuator/health", JsonNode.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().path("status").asText()).isEqualTo("UP");
        assertThat(resp.getHeaders().getFirst("X-Request-Id")).isNotBlank();
    }

    @Test
    void gatewayShouldRouteUsersPathAndPropagateRequestId() throws Exception {
        String token = prepareSession("smoke-sid-1", 10L, 1L);
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(token);
            ResponseEntity<JsonNode> resp = restTemplate.exchange(
                    "/api/v1/users/smoke", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            String callerReqId = resp.getHeaders().getFirst("X-Request-Id");
            assertThat(callerReqId).isNotBlank();
            assertThat(resp.getBody()).isNotNull();
            assertThat(resp.getBody().path("path").asText()).isEqualTo("/api/v1/users/smoke");
            assertThat(resp.getBody().path("receivedRequestId").asText()).isEqualTo(callerReqId);
        } finally {
            redisTemplate.delete("auth:session:smoke-sid-1");
        }
    }

    @Test
    void gatewayShouldRoutePostingsPathAndPropagateRequestId() throws Exception {
        String token = prepareSession("smoke-sid-2", 11L, 1L);
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(token);
            ResponseEntity<JsonNode> resp = restTemplate.exchange(
                    "/api/v1/postings/smoke", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            String callerReqId = resp.getHeaders().getFirst("X-Request-Id");
            assertThat(callerReqId).isNotBlank();
            assertThat(resp.getBody()).isNotNull();
            assertThat(resp.getBody().path("path").asText()).isEqualTo("/api/v1/postings/smoke");
            assertThat(resp.getBody().path("receivedRequestId").asText()).isEqualTo(callerReqId);
        } finally {
            redisTemplate.delete("auth:session:smoke-sid-2");
        }
    }

    private String prepareSession(String sid, long userId, long ver) throws Exception {
        Instant exp = Instant.now().plusSeconds(300);
        Map<String, Object> session = new LinkedHashMap<>();
        session.put("sessionId", sid);
        session.put("userId", userId);
        session.put("accountKey", "smoke_" + userId);
        session.put("displayName", "Smoke User");
        session.put("credentialVersion", ver);
        session.put("roleCodes", List.of("DATA_ANALYST"));
        session.put("permissionCodes", List.of("posting:read"));
        session.put("dataScopes", List.of());
        session.put("expiresAt", exp.toString());
        redisTemplate.opsForValue().set("auth:session:" + sid, objectMapper.writeValueAsString(session));

        Base64.Encoder enc = Base64.getUrlEncoder().withoutPadding();
        String hdr = enc.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        Map<String, Object> claims = Map.of(
                "sub", String.valueOf(userId),
                "sid", sid,
                "ver", ver,
                "iat", Instant.now().getEpochSecond(),
                "exp", exp.getEpochSecond()
        );
        String payload = enc.encodeToString(objectMapper.writeValueAsBytes(claims));
        String input = hdr + "." + payload;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(jwtSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return input + "." + enc.encodeToString(mac.doFinal(input.getBytes(StandardCharsets.UTF_8)));
    }
}
