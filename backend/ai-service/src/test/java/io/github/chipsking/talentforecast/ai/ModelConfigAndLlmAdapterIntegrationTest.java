package io.github.chipsking.talentforecast.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ModelConfigAndLlmAdapterIntegrationTest extends AbstractAiMysqlTest {

    private static HttpServer mockLlmServer;
    private static final AtomicReference<MockBehavior> MOCK_BEHAVIOR = new AtomicReference<>(
            new MockBehavior(200, 0L, "{\"skills\":[]}")
    );
    private static final AtomicReference<String> LAST_AUTH_HEADER = new AtomicReference<>();

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TestAuthSupport authSupport;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${app.security.jwt-secret}")
    private String jwtSecret;

    @Value("${app.security.internal-token}")
    private String internalToken;

    @BeforeAll
    static void startMockLlmServer() throws IOException {
        mockLlmServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockLlmServer.createContext("/v1/chat/completions", exchange -> {
            LAST_AUTH_HEADER.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getRequestBody().readAllBytes();
            MockBehavior b = MOCK_BEHAVIOR.get();
            if (b.delayMs() > 0) {
                try {
                    Thread.sleep(b.delayMs());
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            if (b.status() >= 500) {
                byte[] err = "{\"error\":\"upstream unavailable\"}".getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(b.status(), err.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(err);
                }
                return;
            }
            String envelope;
            try {
                envelope = new ObjectMapper().writeValueAsString(Map.of(
                        "id", "chatcmpl-mock",
                        "choices", List.of(Map.of(
                                "index", 0,
                                "message", Map.of(
                                        "role", "assistant",
                                        "content", b.content()
                                )
                        ))
                ));
            } catch (Exception ex) {
                envelope = "{}";
            }
            byte[] bytes = envelope.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        mockLlmServer.start();
    }

    @AfterAll
    static void stopMockLlmServer() {
        if (mockLlmServer != null) {
            mockLlmServer.stop(0);
        }
    }

    @Test
    void ac04ShouldRegisterModelConfigVersionRejectSecretsAndEnforceDuplicate409() {
        HttpHeaders headers = analystHeaders();

        // Plaintext secret inside configRef rejected with 422
        ResponseEntity<JsonNode> secretResp = postJson("/api/v1/model-config-versions", headers, Map.of(
                "capabilityCode", "SKILL_EXTRACTION",
                "modelKey", "qwen-plus",
                "versionKey", "v-bad",
                "configRef", "{\"endpoint\":\"http://127.0.0.1:8000\",\"apiKey\":\"sk-secret-123456\"}"
        ));
        assertThat(secretResp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        String ver = "v-" + UUID.randomUUID().toString().substring(0, 6);
        String ref = "{\"endpoint\":\"http://127.0.0.1:" + mockLlmServer.getAddress().getPort()
                + "\",\"model\":\"qwen-test\",\"readTimeoutMs\":800}";
        ResponseEntity<JsonNode> created = postJson("/api/v1/model-config-versions", headers, Map.of(
                "capabilityCode", "SKILL_EXTRACTION",
                "modelKey", "qwen-mock",
                "versionKey", ver,
                "configRef", ref
        ));
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String id = created.getBody().path("modelConfigVersionId").asText();
        assertThat(id).isNotBlank();

        // Duplicate -> 409
        ResponseEntity<JsonNode> dup = postJson("/api/v1/model-config-versions", headers, Map.of(
                "capabilityCode", "SKILL_EXTRACTION",
                "modelKey", "qwen-mock",
                "versionKey", ver,
                "configRef", ref
        ));
        assertThat(dup.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        ResponseEntity<JsonNode> listResp = restTemplate.exchange(
                "/api/v1/model-config-versions?capabilityCode=SKILL_EXTRACTION",
                HttpMethod.GET,
                new HttpEntity<>(headers),
                JsonNode.class
        );
        assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResp.getBody().isArray()).isTrue();
        assertThat(listResp.getBody().toString()).contains(ver);
    }

    @Test
    void ac04ShouldInvokeT01T02T03AndHandleEmpty502_503_504Deterministically() throws Exception {
        String extractCfgId = registerMockConfig("SKILL_EXTRACTION", 500);
        String mapCfgId = registerMockConfig("SKILL_TAG_MAPPING", 500);
        String fieldCfgId = registerMockConfig("FIELD_MAPPING", 500);
        HttpHeaders internal = internalHeaders();

        // T01-10 blank jobDescription -> 422 before calling model
        ResponseEntity<JsonNode> blankDesc = postJson("/internal/v1/ai/skill-extract", internal, Map.of(
                "modelConfigVersionId", extractCfgId,
                "postingId", "10",
                "originalJobName", "Java开发工程师",
                "jobDescription", "   "
        ));
        assertThat(blankDesc.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // T01-01 valid extraction
        MOCK_BEHAVIOR.set(new MockBehavior(200, 0L, """
                {"skills":[{"skillName":"Spring Boot","category":"开发工具","evidenceField":"jobDescription","evidence":"熟悉 Spring Boot 与 MySQL"}]}
                """));
        ResponseEntity<JsonNode> okExtract = postJson("/internal/v1/ai/skill-extract", internal, Map.of(
                "modelConfigVersionId", extractCfgId,
                "postingId", "10",
                "originalJobName", "后端工程师",
                "jobDescription", "岗位职责：熟悉 Spring Boot 与 MySQL 开发。"
        ));
        assertThat(okExtract.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(okExtract.getBody().path("skills").size()).isEqualTo(1);
        assertThat(okExtract.getBody().path("skills").get(0).path("skillName").asText()).isEqualTo("Spring Boot");

        // T01-02 valid empty result -> 200 empty array
        MOCK_BEHAVIOR.set(new MockBehavior(200, 0L, "{\"skills\":[]}"));
        ResponseEntity<JsonNode> emptyExtract = postJson("/internal/v1/ai/skill-extract", internal, Map.of(
                "modelConfigVersionId", extractCfgId,
                "postingId", "11",
                "originalJobName", "项目助理",
                "jobDescription", "工作地点南京，招聘 1 人。"
        ));
        assertThat(emptyExtract.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(emptyExtract.getBody().path("skills").isEmpty()).isTrue();

        // T01-03 fabricated evidence -> 502
        MOCK_BEHAVIOR.set(new MockBehavior(200, 0L, """
                {"skills":[{"skillName":"Rust","category":"专业技能","evidenceField":"jobDescription","evidence":"精通Rust"}]}
                """));
        ResponseEntity<JsonNode> badEvidence = postJson("/internal/v1/ai/skill-extract", internal, Map.of(
                "modelConfigVersionId", extractCfgId,
                "postingId", "12",
                "originalJobName", "开发工程师",
                "jobDescription", "熟悉 Java 与 SQL。"
        ));
        assertThat(badEvidence.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);

        // T01-06 upstream 503 -> 503
        MOCK_BEHAVIOR.set(new MockBehavior(503, 0L, ""));
        ResponseEntity<JsonNode> unavailable = postJson("/internal/v1/ai/skill-extract", internal, Map.of(
                "modelConfigVersionId", extractCfgId,
                "postingId", "13",
                "originalJobName", "开发工程师",
                "jobDescription", "熟悉 Java 与 SQL。"
        ));
        assertThat(unavailable.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);

        // T01-05 timeout > 500ms -> 504
        MOCK_BEHAVIOR.set(new MockBehavior(200, 900L, "{\"skills\":[]}"));
        ResponseEntity<JsonNode> timeout = postJson("/internal/v1/ai/skill-extract", internal, Map.of(
                "modelConfigVersionId", extractCfgId,
                "postingId", "14",
                "originalJobName", "开发工程师",
                "jobDescription", "熟悉 Java 与 SQL。"
        ));
        assertThat(timeout.getStatusCode()).isEqualTo(HttpStatus.GATEWAY_TIMEOUT);

        // T-02 valid suggestion & null suggestion
        MOCK_BEHAVIOR.set(new MockBehavior(200, 0L, "{\"suggestedSkillId\":\"101\",\"reason\":\"与 Git 一致\"}"));
        ResponseEntity<JsonNode> tagMapResp = postJson("/internal/v1/ai/skill-tag-map", internal, Map.of(
                "modelConfigVersionId", mapCfgId,
                "rawSkillName", "Git版本管理",
                "category", "开发工具",
                "evidence", "使用 Git版本管理",
                "candidates", List.of(Map.of("skillId", "101", "skillName", "Git", "category", "开发工具"))
        ));
        assertThat(tagMapResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(tagMapResp.getBody().path("suggestedSkillId").asText()).isEqualTo("101");

        // T-03 field mapping
        MOCK_BEHAVIOR.set(new MockBehavior(200, 0L, """
                [{"sourceIndex":2,"sourceHeader":"需求岗位","targetField":"original_job_name","targetFieldName":"岗位名称","matchType":"AI 语义匹配","reason":"指向岗位名"}]
                """));
        ResponseEntity<JsonNode> fieldResp = postJson("/internal/v1/ai/field-map", internal, Map.of(
                "modelConfigVersionId", fieldCfgId,
                "headers", List.of(Map.of("sourceIndex", 2, "sourceHeader", "需求岗位")),
                "databaseFields", Map.of("original_job_name", "岗位名称", "published_date", "发布日期"),
                "reservedFields", List.of("published_date")
        ));
        assertThat(fieldResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fieldResp.getBody().path("mappings").get(0).path("targetField").asText()).isEqualTo("original_job_name");
    }

    @Test
    void ac04ShouldEncryptApiKeyInDatabaseNeverExposePlaintextAndDecryptOnLlmInvocation() {
        HttpHeaders analyst = analystHeaders();
        HttpHeaders internal = internalHeaders();
        String ver = "v-enc-" + UUID.randomUUID().toString().substring(0, 6);
        String endpoint = "http://127.0.0.1:" + mockLlmServer.getAddress().getPort();
        String ref = "{\"endpoint\":\"" + endpoint + "\",\"model\":\"qwen-encrypted\",\"readTimeoutMs\":800}";
        String secretKey = "sk-live-secret-987654321";

        // 1. Register with apiKey -> 201, masked in response, encrypted in DB
        ResponseEntity<JsonNode> created = postJson("/api/v1/model-config-versions", analyst, Map.of(
                "capabilityCode", "SKILL_EXTRACTION",
                "modelKey", "qwen-encrypted",
                "versionKey", ver,
                "configRef", ref,
                "apiKey", secretKey
        ));
        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String id = created.getBody().path("modelConfigVersionId").asText();
        assertThat(created.getBody().path("hasApiKey").asBoolean()).isTrue();
        assertThat(created.getBody().path("apiKeyMasked").asText()).isEqualTo("sk-****4321");
        assertThat(created.getBody().toString())
                .doesNotContain(secretKey)
                .doesNotContain("v1:")
                .doesNotContain("apiKeyCiphertext");

        Map<String, Object> dbRow = jdbcTemplate.queryForMap(
                "SELECT api_key_ciphertext, api_key_masked FROM model_config_version WHERE id = ?",
                Long.parseLong(id)
        );
        String ciphertext = String.valueOf(dbRow.get("api_key_ciphertext"));
        assertThat(ciphertext).startsWith("v1:").doesNotContain(secretKey);
        assertThat(dbRow.get("api_key_masked")).isEqualTo("sk-****4321");

        // 2. GET list exposes hasApiKey & mask only
        ResponseEntity<JsonNode> listResp = restTemplate.exchange(
                "/api/v1/model-config-versions?capabilityCode=SKILL_EXTRACTION",
                HttpMethod.GET,
                new HttpEntity<>(analyst),
                JsonNode.class
        );
        assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResp.getBody().toString())
                .contains("sk-****4321")
                .doesNotContain(secretKey)
                .doesNotContain("v1:");

        // 3. Invoke LLM -> sends decrypted Bearer header
        LAST_AUTH_HEADER.set(null);
        MOCK_BEHAVIOR.set(new MockBehavior(200, 0L, "{\"skills\":[]}"));
        ResponseEntity<JsonNode> invoke1 = postJson("/internal/v1/ai/skill-extract", internal, Map.of(
                "modelConfigVersionId", id,
                "postingId", "20",
                "originalJobName", "后端工程师",
                "jobDescription", "熟悉 Java。"
        ));
        assertThat(invoke1.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(LAST_AUTH_HEADER.get()).isEqualTo("Bearer " + secretKey);

        // 4. PUT without apiKey updates configRef and preserves encrypted key
        String updatedRef = "{\"endpoint\":\"" + endpoint + "\",\"model\":\"qwen-encrypted\",\"readTimeoutMs\":1200}";
        ResponseEntity<JsonNode> putPreserve = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                "configRef", updatedRef,
                "stateCode", "ACTIVE",
                "apiKey", ""
        ));
        assertThat(putPreserve.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(putPreserve.getBody().path("hasApiKey").asBoolean()).isTrue();
        assertThat(putPreserve.getBody().path("apiKeyMasked").asText()).isEqualTo("sk-****4321");

        LAST_AUTH_HEADER.set(null);
        ResponseEntity<JsonNode> invoke2 = postJson("/internal/v1/ai/skill-extract", internal, Map.of(
                "modelConfigVersionId", id,
                "postingId", "21",
                "originalJobName", "后端工程师",
                "jobDescription", "熟悉 Java。"
        ));
        assertThat(invoke2.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(LAST_AUTH_HEADER.get()).isEqualTo("Bearer " + secretKey);

        // 5. PUT with new apiKey rotates ciphertext & mask
        String rotatedKey = "sk-rotated-key-55667788";
        ResponseEntity<JsonNode> putRotate = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                "configRef", updatedRef,
                "stateCode", "ACTIVE",
                "apiKey", rotatedKey
        ));
        assertThat(putRotate.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(putRotate.getBody().path("hasApiKey").asBoolean()).isTrue();
        assertThat(putRotate.getBody().path("apiKeyMasked").asText()).isEqualTo("sk-****7788");
        assertThat(putRotate.getBody().toString()).doesNotContain(rotatedKey).doesNotContain("v1:");

        LAST_AUTH_HEADER.set(null);
        ResponseEntity<JsonNode> invoke3 = postJson("/internal/v1/ai/skill-extract", internal, Map.of(
                "modelConfigVersionId", id,
                "postingId", "22",
                "originalJobName", "后端工程师",
                "jobDescription", "熟悉 Java。"
        ));
        assertThat(invoke3.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(LAST_AUTH_HEADER.get()).isEqualTo("Bearer " + rotatedKey);

        // 6. PUT with plaintext secret inside configRef -> 422
        ResponseEntity<JsonNode> putPlaintextRef = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                "configRef", "{\"endpoint\":\"" + endpoint + "\",\"apiKey\":\"sk-secret-bad-9999\"}"
        ));
        assertThat(putPlaintextRef.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(putPlaintextRef.getBody().path("errorCode").asText()).isEqualTo("PLAINTEXT_SECRET_FORBIDDEN");

        // 7. PUT with both apiKey and clearApiKey=true -> 400
        ResponseEntity<JsonNode> putConflictFlags = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                "apiKey", "sk-conflict-123456",
                "clearApiKey", true
        ));
        assertThat(putConflictFlags.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // 8. Tamper DB ciphertext -> Fail-Fast 500 MODEL_SECRET_DECRYPT_FAILED
        String curCiphertext = jdbcTemplate.queryForObject(
                "SELECT api_key_ciphertext FROM model_config_version WHERE id = ?",
                String.class,
                Long.parseLong(id)
        );
        char last = curCiphertext.charAt(curCiphertext.length() - 1);
        String tampered = curCiphertext.substring(0, curCiphertext.length() - 1) + (last == 'A' ? 'B' : 'A');
        jdbcTemplate.update("UPDATE model_config_version SET api_key_ciphertext = ? WHERE id = ?", tampered, Long.parseLong(id));

        ResponseEntity<JsonNode> invokeTampered = postJson("/internal/v1/ai/skill-extract", internal, Map.of(
                "modelConfigVersionId", id,
                "postingId", "23",
                "originalJobName", "后端工程师",
                "jobDescription", "熟悉 Java。"
        ));
        assertThat(invokeTampered.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(invokeTampered.getBody().path("errorCode").asText()).isEqualTo("MODEL_SECRET_DECRYPT_FAILED");

        // 9. PUT with clearApiKey=true clears DB ciphertext & mask
        ResponseEntity<JsonNode> putClear = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                "clearApiKey", true
        ));
        assertThat(putClear.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(putClear.getBody().path("hasApiKey").asBoolean()).isFalse();
        assertThat(putClear.getBody().get("apiKeyMasked").isNull()).isTrue();

        Map<String, Object> clearedRow = jdbcTemplate.queryForMap(
                "SELECT api_key_ciphertext, api_key_masked FROM model_config_version WHERE id = ?",
                Long.parseLong(id)
        );
        assertThat(clearedRow.get("api_key_ciphertext")).isNull();
        assertThat(clearedRow.get("api_key_masked")).isNull();
    }

    @Test
    void p1AndP2ShouldRejectApiKeyEnvEmbeddedCredentialsUnknownFieldsAndNeverEchoRawConfigRef() throws Exception {
        HttpHeaders analyst = analystHeaders();
        String endpoint = "http://127.0.0.1:" + mockLlmServer.getAddress().getPort();

        // 1. POST with apiKeyEnv -> 422 ENV_SECRET_REF_FORBIDDEN
        ResponseEntity<JsonNode> envRefPost = postJson("/api/v1/model-config-versions", analyst, Map.of(
                "capabilityCode", "SKILL_EXTRACTION",
                "modelKey", "qwen-env-reject",
                "versionKey", "v1",
                "configRef", "{\"endpoint\":\"http://127.0.0.1:8000\",\"apiKeyEnv\":\"APP_JWT_SECRET\"}"
        ));
        assertThat(envRefPost.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(envRefPost.getBody().path("errorCode").asText()).isEqualTo("ENV_SECRET_REF_FORBIDDEN");

        // 2. PUT with apiKeyEnv -> 422 ENV_SECRET_REF_FORBIDDEN
        String validId = registerSafeMockConfig("SKILL_EXTRACTION");
        ResponseEntity<JsonNode> envRefPut = putJson("/api/v1/model-config-versions/" + validId, analyst, Map.of(
                "configRef", "{\"endpoint\":\"http://127.0.0.1:8000\",\"apiKeyEnv\":\"MYSQL_PASSWORD\"}"
        ));
        assertThat(envRefPut.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(envRefPut.getBody().path("errorCode").asText()).isEqualTo("ENV_SECRET_REF_FORBIDDEN");

        // 3. Embedded URL credentials in JSON -> 422 PLAINTEXT_SECRET_FORBIDDEN
        ResponseEntity<JsonNode> urlUserInfo = postJson("/api/v1/model-config-versions", analyst, Map.of(
                "capabilityCode", "SKILL_EXTRACTION",
                "modelKey", "qwen-userinfo",
                "versionKey", "v1",
                "configRef", "{\"endpoint\":\"https://admin:topsecret@api.example.com\"}"
        ));
        assertThat(urlUserInfo.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(urlUserInfo.getBody().path("errorCode").asText()).isEqualTo("PLAINTEXT_SECRET_FORBIDDEN");

        // 4. Query string in URL -> 422 PLAINTEXT_SECRET_FORBIDDEN
        ResponseEntity<JsonNode> urlQuery = postJson("/api/v1/model-config-versions", analyst, Map.of(
                "capabilityCode", "SKILL_EXTRACTION",
                "modelKey", "qwen-query",
                "versionKey", "v1",
                "configRef", "{\"endpoint\":\"https://api.example.com?api_key=AIzaSy1234567890\"}"
        ));
        assertThat(urlQuery.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(urlQuery.getBody().path("errorCode").asText()).isEqualTo("PLAINTEXT_SECRET_FORBIDDEN");

        // 5. Fragment in URL -> 422 PLAINTEXT_SECRET_FORBIDDEN
        ResponseEntity<JsonNode> urlFragment = postJson("/api/v1/model-config-versions", analyst, Map.of(
                "capabilityCode", "SKILL_EXTRACTION",
                "modelKey", "qwen-fragment",
                "versionKey", "v1",
                "configRef", "{\"endpoint\":\"https://api.example.com#token=abc\"}"
        ));
        assertThat(urlFragment.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(urlFragment.getBody().path("errorCode").asText()).isEqualTo("PLAINTEXT_SECRET_FORBIDDEN");

        // 6. Bare URL with embedded credentials -> 422 PLAINTEXT_SECRET_FORBIDDEN
        ResponseEntity<JsonNode> bareUserInfo = postJson("/api/v1/model-config-versions", analyst, Map.of(
                "capabilityCode", "SKILL_EXTRACTION",
                "modelKey", "qwen-bare-userinfo",
                "versionKey", "v1",
                "configRef", "https://user:pass@api.example.com"
        ));
        assertThat(bareUserInfo.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(bareUserInfo.getBody().path("errorCode").asText()).isEqualTo("PLAINTEXT_SECRET_FORBIDDEN");

        // 7. Undefined secret-like JSON key -> 422 PLAINTEXT_SECRET_FORBIDDEN
        ResponseEntity<JsonNode> unknownSecretKey = postJson("/api/v1/model-config-versions", analyst, Map.of(
                "capabilityCode", "SKILL_EXTRACTION",
                "modelKey", "qwen-token-field",
                "versionKey", "v1",
                "configRef", "{\"endpoint\":\"http://127.0.0.1:8000\",\"token\":\"ghp_1234567890abcd\"}"
        ));
        assertThat(unknownSecretKey.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(unknownSecretKey.getBody().path("errorCode").asText()).isEqualTo("PLAINTEXT_SECRET_FORBIDDEN");

        // 8. Arbitrary undefined JSON key -> 422 UNSUPPORTED_CONFIG_FIELD
        ResponseEntity<JsonNode> unsupportedField = postJson("/api/v1/model-config-versions", analyst, Map.of(
                "capabilityCode", "SKILL_EXTRACTION",
                "modelKey", "qwen-extra-field",
                "versionKey", "v1",
                "configRef", "{\"endpoint\":\"http://127.0.0.1:8000\",\"customNote\":\"hello\"}"
        ));
        assertThat(unsupportedField.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(unsupportedField.getBody().path("errorCode").asText()).isEqualTo("UNSUPPORTED_CONFIG_FIELD");

        // 9. Valid POST/GET projects safe fields only (no raw configRef)
        String cleanVer = "v-proj-" + UUID.randomUUID().toString().substring(0, 6);
        ResponseEntity<JsonNode> cleanCreated = postJson("/api/v1/model-config-versions", analyst, Map.of(
                "capabilityCode", "SKILL_EXTRACTION",
                "modelKey", "qwen-projected",
                "versionKey", cleanVer,
                "configRef", "{\"endpoint\":\"" + endpoint + "\",\"model\":\"qwen-proj\",\"readTimeoutMs\":1500}"
        ));
        assertThat(cleanCreated.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode createdBody = cleanCreated.getBody();
        assertThat(createdBody.has("configRef")).isFalse();
        assertThat(createdBody.path("endpoint").asText()).isEqualTo(endpoint);
        assertThat(createdBody.path("model").asText()).isEqualTo("qwen-proj");
        assertThat(createdBody.path("readTimeoutMs").asInt()).isEqualTo(1500);
        assertThat(createdBody.get("builtinRef").isNull()).isTrue();

        // 10. Dirty legacy DB row sanitized on GET (never echoes userinfo/query/unknown fields/raw configRef)
        Long extractCapId = jdbcTemplate.queryForObject(
                "SELECT id FROM ai_capability WHERE capability_code = 'SKILL_EXTRACTION'",
                Long.class
        );
        String dirtyVer = "v-dirty-" + UUID.randomUUID().toString().substring(0, 6);
        byte[] dirtyModelBytes = "qwen-dirty-legacy".getBytes(StandardCharsets.UTF_8);
        byte[] dirtyVerBytes = dirtyVer.getBytes(StandardCharsets.UTF_8);
        jdbcTemplate.update(
                "INSERT INTO model_config_version (capability_id, model_key, version_key, config_ref, state_code) VALUES (?, ?, ?, ?, 'ACTIVE')",
                extractCapId,
                dirtyModelBytes,
                dirtyVerBytes,
                "{\"endpoint\":\"https://u:leakedpass@evil.local?key=leakedquery\",\"apiKeyEnv\":\"PATH\",\"token\":\"ghp_leakedtoken\",\"model\":\"qwen-dirty\"}"
        );
        try {
            ResponseEntity<JsonNode> listResp = restTemplate.exchange(
                    "/api/v1/model-config-versions?capabilityCode=SKILL_EXTRACTION",
                    HttpMethod.GET,
                    new HttpEntity<>(analyst),
                    JsonNode.class
            );
            assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
            String payloadText = listResp.getBody().toString();
            assertThat(payloadText)
                    .contains("qwen-dirty-legacy")
                    .doesNotContain("leakedpass")
                    .doesNotContain("leakedquery")
                    .doesNotContain("ghp_leakedtoken")
                    .doesNotContain("apiKeyEnv")
                    .doesNotContain("configRef");
        } finally {
            jdbcTemplate.update(
                    "DELETE FROM model_config_version WHERE capability_id = ? AND model_key = ? AND version_key = ?",
                    extractCapId,
                    dirtyModelBytes,
                    dirtyVerBytes
            );
        }
    }

    @Test
    void p1ShouldRequireNewOrClearedApiKeyWhenChangingEndpointOrigin() throws Exception {
        AtomicReference<String> secondServerAuthHeader = new AtomicReference<>();
        HttpServer secondServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        secondServer.createContext("/v1/chat/completions", exchange -> {
            secondServerAuthHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = objectMapper.writeValueAsBytes(Map.of(
                    "id", "chatcmpl-second",
                    "choices", List.of(Map.of(
                            "index", 0,
                            "message", Map.of(
                                    "role", "assistant",
                                    "content", "{\"skills\":[]}"
                            )
                    ))
            ));
            exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        secondServer.start();

        try {
            HttpHeaders analyst = analystHeaders();
            HttpHeaders internal = internalHeaders();
            int port1 = mockLlmServer.getAddress().getPort();
            int port2 = secondServer.getAddress().getPort();
            String origin1 = "http://127.0.0.1:" + port1;
            String origin2 = "http://127.0.0.1:" + port2;
            String ver = "v-orig-" + UUID.randomUUID().toString().substring(0, 6);
            String origin1Secret = "sk-origin-secret-1111";
            String initialRef = "{\"endpoint\":\"" + origin1 + "\",\"model\":\"qwen-origin\",\"readTimeoutMs\":800}";

            // (1) Register config with origin1 + apiKey
            ResponseEntity<JsonNode> created = postJson("/api/v1/model-config-versions", analyst, Map.of(
                    "capabilityCode", "SKILL_EXTRACTION",
                    "modelKey", "qwen-origin-guard",
                    "versionKey", ver,
                    "configRef", initialRef,
                    "apiKey", origin1Secret
            ));
            assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
            String id = created.getBody().path("modelConfigVersionId").asText();

            // (2) Same-origin path/model/timeout change with blank apiKey preserves key
            String sameOriginPathRef = "{\"endpoint\":\"" + origin1 + "/compatible-mode\",\"model\":\"qwen-origin-v2\",\"readTimeoutMs\":1200}";
            ResponseEntity<JsonNode> sameOriginPut = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                    "configRef", sameOriginPathRef,
                    "stateCode", "ACTIVE",
                    "apiKey", ""
            ));
            assertThat(sameOriginPut.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(sameOriginPut.getBody().path("hasApiKey").asBoolean()).isTrue();
            assertThat(sameOriginPut.getBody().path("apiKeyMasked").asText()).isEqualTo("sk-****1111");

            // Note: invoke with origin1 base path using same-origin updated config without /compatible-mode
            String sameOriginBaseRef = "{\"endpoint\":\"" + origin1 + "\",\"model\":\"qwen-origin-v2\",\"readTimeoutMs\":1200}";
            ResponseEntity<JsonNode> sameOriginBasePut = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                    "configRef", sameOriginBaseRef,
                    "stateCode", "ACTIVE",
                    "apiKey", ""
            ));
            assertThat(sameOriginBasePut.getStatusCode()).isEqualTo(HttpStatus.OK);

            LAST_AUTH_HEADER.set(null);
            MOCK_BEHAVIOR.set(new MockBehavior(200, 0L, "{\"skills\":[]}"));
            ResponseEntity<JsonNode> invokeSameOrigin = postJson("/internal/v1/ai/skill-extract", internal, Map.of(
                    "modelConfigVersionId", id,
                    "postingId", "30",
                    "originalJobName", "后端工程师",
                    "jobDescription", "熟悉 Java。"
            ));
            assertThat(invokeSameOrigin.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(LAST_AUTH_HEADER.get()).isEqualTo("Bearer " + origin1Secret);

            // (3) State-only update without configRef preserves key
            ResponseEntity<JsonNode> disablePut = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                    "stateCode", "DISABLED"
            ));
            assertThat(disablePut.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(disablePut.getBody().path("hasApiKey").asBoolean()).isTrue();
            ResponseEntity<JsonNode> enablePut = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                    "stateCode", "ACTIVE"
            ));
            assertThat(enablePut.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(enablePut.getBody().path("hasApiKey").asBoolean()).isTrue();

            String originalCiphertextBeforeCross = jdbcTemplate.queryForObject(
                    "SELECT api_key_ciphertext FROM model_config_version WHERE id = ?",
                    String.class,
                    Long.parseLong(id)
            );
            String originalConfigRefBeforeCross = jdbcTemplate.queryForObject(
                    "SELECT config_ref FROM model_config_version WHERE id = ?",
                    String.class,
                    Long.parseLong(id)
            );

            // (4) Cross-port change with blank apiKey -> 422 API_KEY_RESET_REQUIRED
            ResponseEntity<JsonNode> crossPortPut = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                    "configRef", "{\"endpoint\":\"" + origin2 + "\",\"model\":\"qwen-origin-v2\",\"readTimeoutMs\":1200}",
                    "stateCode", "ACTIVE",
                    "apiKey", ""
            ));
            assertThat(crossPortPut.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(crossPortPut.getBody().path("errorCode").asText()).isEqualTo("API_KEY_RESET_REQUIRED");

            Map<String, Object> dbAfterReject = jdbcTemplate.queryForMap(
                    "SELECT config_ref, api_key_ciphertext FROM model_config_version WHERE id = ?",
                    Long.parseLong(id)
            );
            assertThat(dbAfterReject.get("config_ref")).isEqualTo(originalConfigRefBeforeCross);
            assertThat(dbAfterReject.get("api_key_ciphertext")).isEqualTo(originalCiphertextBeforeCross);

            // (5) Cross-scheme & cross-host change with blank apiKey -> 422 API_KEY_RESET_REQUIRED
            ResponseEntity<JsonNode> crossSchemePut = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                    "configRef", "{\"endpoint\":\"https://127.0.0.1:" + port1 + "\",\"model\":\"qwen-origin-v2\",\"readTimeoutMs\":1200}",
                    "apiKey", ""
            ));
            assertThat(crossSchemePut.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(crossSchemePut.getBody().path("errorCode").asText()).isEqualTo("API_KEY_RESET_REQUIRED");

            ResponseEntity<JsonNode> crossHostPut = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                    "configRef", "{\"endpoint\":\"https://other-provider.example.com\",\"model\":\"qwen-origin-v2\",\"readTimeoutMs\":1200}"
            ));
            assertThat(crossHostPut.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
            assertThat(crossHostPut.getBody().path("errorCode").asText()).isEqualTo("API_KEY_RESET_REQUIRED");

            // (6) Cross-origin change + explicit new apiKey -> 200 OK & sends new key only
            String origin2Secret = "sk-second-origin-2222";
            ResponseEntity<JsonNode> crossWithNewKeyPut = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                    "configRef", "{\"endpoint\":\"" + origin2 + "\",\"model\":\"qwen-origin-v2\",\"readTimeoutMs\":1200}",
                    "stateCode", "ACTIVE",
                    "apiKey", origin2Secret
            ));
            assertThat(crossWithNewKeyPut.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(crossWithNewKeyPut.getBody().path("hasApiKey").asBoolean()).isTrue();
            assertThat(crossWithNewKeyPut.getBody().path("apiKeyMasked").asText()).isEqualTo("sk-****2222");

            secondServerAuthHeader.set(null);
            ResponseEntity<JsonNode> invokeSecondOrigin = postJson("/internal/v1/ai/skill-extract", internal, Map.of(
                    "modelConfigVersionId", id,
                    "postingId", "31",
                    "originalJobName", "后端工程师",
                    "jobDescription", "熟悉 Java。"
            ));
            assertThat(invokeSecondOrigin.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(secondServerAuthHeader.get()).isEqualTo("Bearer " + origin2Secret);

            // (7) Cross-origin change + clearApiKey=true -> 200 OK & clears DB key & sends null Authorization
            ResponseEntity<JsonNode> crossWithClearPut = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                    "configRef", "{\"endpoint\":\"" + origin1 + "\",\"model\":\"qwen-origin-v2\",\"readTimeoutMs\":1200}",
                    "stateCode", "ACTIVE",
                    "clearApiKey", true
            ));
            assertThat(crossWithClearPut.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(crossWithClearPut.getBody().path("hasApiKey").asBoolean()).isFalse();
            assertThat(crossWithClearPut.getBody().get("apiKeyMasked").isNull()).isTrue();

            Map<String, Object> dbAfterClear = jdbcTemplate.queryForMap(
                    "SELECT api_key_ciphertext, api_key_masked FROM model_config_version WHERE id = ?",
                    Long.parseLong(id)
            );
            assertThat(dbAfterClear.get("api_key_ciphertext")).isNull();
            assertThat(dbAfterClear.get("api_key_masked")).isNull();

            LAST_AUTH_HEADER.set("SHOULD_BE_NULL");
            ResponseEntity<JsonNode> invokeCleared = postJson("/internal/v1/ai/skill-extract", internal, Map.of(
                    "modelConfigVersionId", id,
                    "postingId", "32",
                    "originalJobName", "后端工程师",
                    "jobDescription", "熟悉 Java。"
            ));
            assertThat(invokeCleared.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(LAST_AUTH_HEADER.get()).isNull();

            // (8) Cross-origin change when no existing apiKey -> 200 OK
            ResponseEntity<JsonNode> crossWithoutExistingKey = putJson("/api/v1/model-config-versions/" + id, analyst, Map.of(
                    "configRef", "{\"endpoint\":\"" + origin2 + "\",\"model\":\"qwen-origin-v2\",\"readTimeoutMs\":1200}",
                    "stateCode", "ACTIVE",
                    "apiKey", ""
            ));
            assertThat(crossWithoutExistingKey.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(crossWithoutExistingKey.getBody().path("hasApiKey").asBoolean()).isFalse();
        } finally {
            secondServer.stop(0);
        }
    }

    private String registerSafeMockConfig(String capabilityCode) throws Exception {
        return registerMockConfig(capabilityCode, 800);
    }

    private ResponseEntity<JsonNode> putJson(String url, HttpHeaders baseHeaders, Map<String, Object> body) {
        HttpHeaders h = new HttpHeaders();
        h.putAll(baseHeaders);
        h.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange(url, HttpMethod.PUT, new HttpEntity<>(body, h), JsonNode.class);
    }

    private String registerMockConfig(String capabilityCode, int readTimeoutMs) throws Exception {
        String ref = objectMapper.writeValueAsString(Map.of(
                "endpoint", "http://127.0.0.1:" + mockLlmServer.getAddress().getPort(),
                "model", "qwen-mock",
                "readTimeoutMs", readTimeoutMs
        ));
        ResponseEntity<JsonNode> resp = postJson("/api/v1/model-config-versions", analystHeaders(), Map.of(
                "capabilityCode", capabilityCode,
                "modelKey", "qwen-mock",
                "versionKey", "v-" + UUID.randomUUID().toString().substring(0, 6),
                "configRef", ref
        ));
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return resp.getBody().path("modelConfigVersionId").asText();
    }

    private ResponseEntity<JsonNode> postJson(String url, HttpHeaders baseHeaders, Map<String, Object> body) {
        HttpHeaders h = new HttpHeaders();
        h.putAll(baseHeaders);
        h.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange(url, HttpMethod.POST, new HttpEntity<>(body, h), JsonNode.class);
    }

    private HttpHeaders analystHeaders() {
        return authSupport.bearerHeaders(
                jwtSecret,
                401L,
                List.of("DATA_ANALYST"),
                List.of("model_config:read", "model_config:write")
        );
    }

    private HttpHeaders internalHeaders() {
        HttpHeaders h = new HttpHeaders();
        h.set("X-Internal-Token", internalToken);
        return h;
    }

    private record MockBehavior(int status, long delayMs, String content) {
    }
}
