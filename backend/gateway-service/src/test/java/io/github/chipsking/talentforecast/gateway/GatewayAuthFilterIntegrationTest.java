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
import org.springframework.http.MediaType;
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

// Implements: REQ-11, AC-11, D-04
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class GatewayAuthFilterIntegrationTest extends AbstractGatewayRedisTest {

    private static HttpServer downstream;
    private static final ObjectMapper STATIC_MAPPER = new ObjectMapper();

    @DynamicPropertySource
    static void registerDownstream(DynamicPropertyRegistry registry) throws IOException {
        if (downstream == null) {
            downstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            downstream.createContext("/", exchange -> {
                Map<String, String> echoed = new LinkedHashMap<>();
                exchange.getRequestHeaders().forEach((k, v) -> {
                    if (!v.isEmpty()) {
                        echoed.put(k, String.join(",", v));
                    }
                });
                byte[] bytes = STATIC_MAPPER.writeValueAsBytes(Map.of(
                        "path", exchange.getRequestURI().getPath(),
                        "headers", echoed
                ));
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            });
            downstream.start();
        }
        String baseUri = "http://127.0.0.1:" + downstream.getAddress().getPort();
        registry.add("app.routes.user-uri", () -> baseUri);
        registry.add("app.routes.data-uri", () -> baseUri);
        registry.add("app.routes.ai-uri", () -> baseUri);
        registry.add("app.routes.curriculum-uri", () -> baseUri);
    }

    @AfterAll
    static void stopDownstream() {
        if (downstream != null) {
            downstream.stop(0);
            downstream = null;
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

    @Value("${app.security.gateway-signing-secret}")
    private String gatewaySigningSecret;

    @Test
    void ac11ShouldRejectMissingTamperedExpiredOrRevokedTokenWith401ErrorView() throws Exception {
        // 1. Missing token
        ResponseEntity<JsonNode> noToken = restTemplate.getForEntity("/api/v1/users/profile", JsonNode.class);
        assert401ErrorView(noToken);

        // 2. Tampered signature
        String validSid = "gw-sid-valid";
        String validToken = createSessionAndJwt(validSid, 501L, 1L, Instant.now().plusSeconds(300));
        String tamperedToken = validToken.substring(0, validToken.length() - 4) + "AAAA";
        assert401ErrorView(callGet("/api/v1/users/profile", tamperedToken));

        // 3. Expired token
        String expiredToken = issueJwt("gw-sid-exp", 501L, 1L, Instant.now().minusSeconds(10));
        assert401ErrorView(callGet("/api/v1/users/profile", expiredToken));

        // 4. Version mismatch against Redis session
        String staleVersionToken = issueJwt(validSid, 501L, 0L, Instant.now().plusSeconds(300));
        assert401ErrorView(callGet("/api/v1/users/profile", staleVersionToken));

        // 5. Revoked Redis session
        redisTemplate.delete("auth:session:" + validSid);
        assert401ErrorView(callGet("/api/v1/users/profile", validToken));
    }

    @Test
    void ac11ShouldStripClientForgedHeadersAndInjectSignedInternalHeaders() throws Exception {
        String sid = "gw-sid-signed";
        String token = createSessionAndJwt(sid, 707L, 2L, Instant.now().plusSeconds(300));
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(token);
            headers.set("X-Request-Id", "req-gw-strip-01");
            headers.set("X-User-Id", "99999");
            headers.set("X-Session-Id", "forged-sid");
            headers.set("X-User-Roles", "SYSTEM_ADMIN");
            headers.set("X-User-Permissions", "user:disable");
            headers.set("X-Gateway-Signature", "forged-sig");
            headers.set("X-Internal-Token", "forged-internal-token");

            ResponseEntity<JsonNode> resp = restTemplate.exchange(
                    "/api/v1/postings", HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);

            assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
            JsonNode echoedHeaders = resp.getBody().path("headers");
            String uid = headerIgnoreCase(echoedHeaders, "X-User-Id");
            String rSid = headerIgnoreCase(echoedHeaders, "X-Session-Id");
            String roles = headerIgnoreCase(echoedHeaders, "X-User-Roles");
            String perms = headerIgnoreCase(echoedHeaders, "X-User-Permissions");
            String ts = headerIgnoreCase(echoedHeaders, "X-Gateway-Timestamp");
            String sig = headerIgnoreCase(echoedHeaders, "X-Gateway-Signature");
            String reqId = headerIgnoreCase(echoedHeaders, "X-Request-Id");

            assertThat(uid).isEqualTo("707");
            assertThat(rSid).isEqualTo(sid);
            assertThat(roles).isEqualTo("DATA_ANALYST");
            assertThat(perms).isEqualTo("posting:read,skill:read");
            assertThat(reqId).isEqualTo("req-gw-strip-01");
            assertThat(headerIgnoreCase(echoedHeaders, "X-Internal-Token")).isNull();

            String payload = String.join("|", uid, rSid, roles, perms, ts, reqId);
            String expectedSig = hmacBase64(gatewaySigningSecret, payload);
            assertThat(sig).isEqualTo(expectedSig);
        } finally {
            redisTemplate.delete("auth:session:" + sid);
        }
    }

    @Test
    void ac11PublicLoginShouldAllowAnonymousButStillStripForgedUserHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-User-Id", "1");
        headers.set("X-User-Roles", "SYSTEM_ADMIN");
        headers.set("X-Gateway-Signature", "fake");

        ResponseEntity<JsonNode> resp = restTemplate.exchange(
                "/api/v1/auth/login",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("accountKey", "demo", "password", "123456"), headers),
                JsonNode.class
        );
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode echoedHeaders = resp.getBody().path("headers");
        assertThat(headerIgnoreCase(echoedHeaders, "X-User-Id")).isNull();
        assertThat(headerIgnoreCase(echoedHeaders, "X-User-Roles")).isNull();
        assertThat(headerIgnoreCase(echoedHeaders, "X-Gateway-Signature")).isNull();
    }

    private ResponseEntity<JsonNode> callGet(String url, String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);
        return restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
    }

    private static void assert401ErrorView(ResponseEntity<JsonNode> resp) {
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().path("errorCode").asText()).isNotBlank();
        assertThat(resp.getBody().path("message").asText()).isNotBlank();
        assertThat(resp.getBody().path("requestId").asText()).isNotBlank();
    }

    private static String headerIgnoreCase(JsonNode headersNode, String target) {
        var fields = headersNode.fields();
        while (fields.hasNext()) {
            var entry = fields.next();
            if (entry.getKey().equalsIgnoreCase(target)) {
                return entry.getValue().asText();
            }
        }
        return null;
    }

    private String createSessionAndJwt(String sid, long userId, long ver, Instant exp) throws Exception {
        Map<String, Object> session = new LinkedHashMap<>();
        session.put("sessionId", sid);
        session.put("userId", userId);
        session.put("accountKey", "analyst_" + userId);
        session.put("displayName", "Analyst");
        session.put("credentialVersion", ver);
        session.put("roleCodes", List.of("DATA_ANALYST"));
        session.put("permissionCodes", List.of("posting:read", "skill:read"));
        session.put("dataScopes", List.of());
        session.put("expiresAt", exp.toString());
        redisTemplate.opsForValue().set("auth:session:" + sid, objectMapper.writeValueAsString(session));
        return issueJwt(sid, userId, ver, exp);
    }

    private String issueJwt(String sid, long userId, long ver, Instant exp) throws Exception {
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

    private static String hmacBase64(String secret, String payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return Base64.getEncoder().encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    }
}
