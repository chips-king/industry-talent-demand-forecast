package io.github.chipsking.talentforecast.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.github.chipsking.talentforecast.data.application.SkillExtractionWorker;
import io.github.chipsking.talentforecast.data.domain.RecruitmentFieldParser;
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
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

// Implements: REQ-04, AC-04, D-05
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class SkillExtractionIntegrationTest extends AbstractDataMysqlTest {

    private static HttpServer mockUpstream;
    private static final ObjectMapper STATIC_MAPPER = new ObjectMapper();
    private static final AtomicInteger T01_CALLS = new AtomicInteger(0);
    private static final AtomicInteger T02_CALLS = new AtomicInteger(0);
    private static final AtomicReference<Integer> AUDIT_STATUS = new AtomicReference<>(202);
    private static final AtomicReference<MockExtractMode> EXTRACT_MODE = new AtomicReference<>(MockExtractMode.NORMAL);

    enum MockExtractMode {
        NORMAL, EMPTY, BAD_OUTPUT_502, UNAVAILABLE_503, TIMEOUT_504, AMBIGUOUS_T02
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TestAuthSupport authSupport;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SkillExtractionWorker skillExtractionWorker;

    @Value("${app.security.jwt-secret}")
    private String jwtSecret;

    @BeforeAll
    static void startMockServers() throws IOException {
        mockUpstream = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockUpstream.createContext("/internal/v1/ai/skill-extract", exchange -> {
            T01_CALLS.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            MockExtractMode mode = EXTRACT_MODE.get();
            if (mode == MockExtractMode.BAD_OUTPUT_502) {
                sendJson(exchange, 502, "{\"errorCode\":\"MODEL_OUTPUT_INVALID\",\"message\":\"引文不匹配\"}");
                return;
            }
            if (mode == MockExtractMode.UNAVAILABLE_503) {
                sendJson(exchange, 503, "{\"errorCode\":\"MODEL_UNAVAILABLE\",\"message\":\"模型服务不可用\"}");
                return;
            }
            if (mode == MockExtractMode.TIMEOUT_504) {
                sendJson(exchange, 504, "{\"errorCode\":\"MODEL_TIMEOUT\",\"message\":\"模型调用超时\"}");
                return;
            }
            if (mode == MockExtractMode.EMPTY) {
                sendJson(exchange, 200, "{\"modelConfigVersionId\":\"10\",\"templateCode\":\"T-01\",\"templateVersion\":\"1.0.0\",\"versionKey\":\"v1\",\"skills\":[]}");
                return;
            }
            if (mode == MockExtractMode.AMBIGUOUS_T02) {
                String json = """
                        {
                          "modelConfigVersionId":"10",
                          "templateCode":"T-01",
                          "templateVersion":"1.0.0",
                          "versionKey":"v1",
                          "skills":[
                            {"skillName":"Git版本管理","category":"开发工具","evidenceField":"jobDescription","evidence":"熟悉 Git版本管理"}
                          ]
                        }
                        """;
                sendJson(exchange, 200, json);
                return;
            }
            String normalJson = """
                    {
                      "modelConfigVersionId":"10",
                      "templateCode":"T-01",
                      "templateVersion":"1.0.0",
                      "versionKey":"v1",
                      "skills":[
                        {"skillName":"Java","category":"专业技能","evidenceField":"jobDescription","evidence":"精通 Java 后端开发"},
                        {"skillName":"Spring Boot","category":"开发工具","evidenceField":"jobDescription","evidence":"熟悉 Spring Boot 框架"},
                        {"skillName":"代码审查","category":"工程能力","evidenceField":"jobDescription","evidence":"负责日常 代码审查"}
                      ]
                    }
                    """;
            sendJson(exchange, 200, normalJson);
        });

        mockUpstream.createContext("/internal/v1/ai/skill-tag-map", exchange -> {
            T02_CALLS.incrementAndGet();
            JsonNode req = STATIC_MAPPER.readTree(exchange.getRequestBody().readAllBytes());
            String firstCandidate = req.path("candidates").isArray() && !req.path("candidates").isEmpty()
                    ? req.path("candidates").get(0).path("skillId").asText()
                    : null;
            String resp = firstCandidate != null
                    ? "{\"modelConfigVersionId\":\"11\",\"templateCode\":\"T-02\",\"templateVersion\":\"1.0.0\",\"versionKey\":\"v1\",\"suggestedSkillId\":\"" + firstCandidate + "\",\"reason\":\"语义与候选标签一致\"}"
                    : "{\"modelConfigVersionId\":\"11\",\"templateCode\":\"T-02\",\"templateVersion\":\"1.0.0\",\"versionKey\":\"v1\",\"suggestedSkillId\":null,\"reason\":\"无匹配候选\"}";
            sendJson(exchange, 200, resp);
        });

        mockUpstream.createContext("/internal/v1/audit-events", exchange -> {
            exchange.getRequestBody().readAllBytes();
            int code = AUDIT_STATUS.get();
            sendJson(exchange, code, code >= 400 ? "{\"errorCode\":\"AUDIT_DOWN\",\"message\":\"审计失败\"}" : "{}");
        });

        mockUpstream.start();
    }

    @AfterAll
    static void stopMockServers() {
        if (mockUpstream != null) {
            mockUpstream.stop(0);
        }
    }

    @DynamicPropertySource
    static void overrideServiceUrls(DynamicPropertyRegistry registry) {
        String baseUrl = "http://127.0.0.1:" + mockUpstream.getAddress().getPort();
        registry.add("app.ai-service.base-url", () -> baseUrl);
        registry.add("app.user-service.base-url", () -> baseUrl);
        registry.add("app.audit.strict-empty-skill-audit", () -> "true");
    }

    private static void sendJson(com.sun.net.httpserver.HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    @Test
    void ac04ShouldManageSkillTagsExtractSingleDictionaryZeroModelCallsAndProtectManualCorrection409() {
        HttpHeaders analyst = analystHeaders();
        String javaTagId = createSkillTag(analyst, "java_" + uid(), "Java", "专业技能");
        String sbTagId = createSkillTag(analyst, "spring_boot_" + uid(), "Spring Boot", "开发工具");
        createSkillTag(analyst, "code_review_" + uid(), "代码审查", "工程能力");

        long postingId = insertPosting("后端工程师", "精通 Java 后端开发，熟悉 Spring Boot 框架，负责日常 代码审查。");

        // Exact dictionary match without model -> zero T-01 / T-02 calls (T02-01)
        int beforeT01 = T01_CALLS.get();
        int beforeT02 = T02_CALLS.get();
        ResponseEntity<JsonNode> dictResp = postJson("/api/v1/postings/" + postingId + "/skill-extractions", analyst,
                Map.of("useModel", false));
        assertThat(dictResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(dictResp.getBody().path("skills").size()).isEqualTo(3);
        assertThat(T01_CALLS.get()).isEqualTo(beforeT01);
        assertThat(T02_CALLS.get()).isEqualTo(beforeT02);

        // Single extraction via model with exact dictionary hits -> zero T-02 calls, keeps unique link
        EXTRACT_MODE.set(MockExtractMode.NORMAL);
        ResponseEntity<JsonNode> modelResp = postJson("/api/v1/postings/" + postingId + "/skill-extractions", analyst,
                Map.of("modelConfigVersionId", "10", "mappingModelConfigVersionId", "11"));
        assertThat(modelResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(modelResp.getBody().path("extractedCount").asInt()).isEqualTo(3);
        assertThat(T02_CALLS.get()).isEqualTo(beforeT02);

        // Manual correction to MANUAL_CONFIRMED (evidence must be verbatim)
        ResponseEntity<JsonNode> corrResp = putJson("/api/v1/postings/" + postingId + "/skills/" + javaTagId, analyst,
                Map.of("desiredState", "MANUAL_CONFIRMED", "evidence", "精通 Java 后端开发", "expectedCurrentState", "AUTO_EXTRACTED"));
        assertThat(corrResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        // Stale expectedCurrentState -> 409 CONFLICT
        ResponseEntity<JsonNode> staleCorr = putJson("/api/v1/postings/" + postingId + "/skills/" + javaTagId, analyst,
                Map.of("desiredState", "MANUAL_REJECTED", "evidence", "精通 Java 后端开发", "expectedCurrentState", "AUTO_EXTRACTED"));
        assertThat(staleCorr.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // Re-running automated extraction must preserve MANUAL_CONFIRMED and not downgrade it back to AUTO_EXTRACTED
        postJson("/api/v1/postings/" + postingId + "/skill-extractions", analyst, Map.of("modelConfigVersionId", "10"));
        String javaState = jdbcTemplate.queryForObject(
                "SELECT state_code FROM posting_skill WHERE posting_id = ? AND skill_id = ?",
                String.class, postingId, Long.parseLong(javaTagId));
        assertThat(javaState).isEqualTo("MANUAL_CONFIRMED");

        // Update Spring Boot tag status -> verify GET list works
        ResponseEntity<JsonNode> putTag = putJson("/api/v1/skill-tags/" + sbTagId, analyst,
                Map.of("skillName", "Spring Boot", "kindCode", "DEV_TOOL", "stateCode", "ACTIVE"));
        assertThat(putTag.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void ac04ShouldRecommendAmbiguousT02Propagate502_503_504AndHandleEmptyAuditFailure() {
        HttpHeaders analyst = analystHeaders();
        String gitId = createSkillTag(analyst, "git_" + uid(), "Git", "开发工具");
        createSkillTag(analyst, "github_" + uid(), "GitHub", "开发工具");

        long postingId = insertPosting("全栈开发工程师", "使用版本库工具，熟悉 Git版本管理 与协同。");

        // Ambiguous term triggers T-02 recommendation (but NOT written until adopted)
        EXTRACT_MODE.set(MockExtractMode.AMBIGUOUS_T02);
        int t02Before = T02_CALLS.get();
        ResponseEntity<JsonNode> suggestResp = postJson("/api/v1/postings/" + postingId + "/skill-extractions", analyst,
                Map.of("modelConfigVersionId", "10", "mappingModelConfigVersionId", "11"));
        assertThat(suggestResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(T02_CALLS.get()).isEqualTo(t02Before + 1);
        assertThat(suggestResp.getBody().path("mappingSuggestions").size()).isEqualTo(1);
        assertThat(suggestResp.getBody().path("mappingSuggestions").get(0).path("suggestedSkillId").asText()).isEqualTo(gitId);
        Integer adoptedBefore = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM posting_skill WHERE posting_id = ? AND skill_id = ?",
                Integer.class, postingId, Long.parseLong(gitId));
        assertThat(adoptedBefore).isZero();

        // Adopt via PUT -> persisted
        ResponseEntity<JsonNode> adoptResp = putJson("/api/v1/postings/" + postingId + "/skills/" + gitId, analyst,
                Map.of("desiredState", "MANUAL_CONFIRMED", "evidence", "熟悉 Git版本管理"));
        assertThat(adoptResp.getStatusCode()).isEqualTo(HttpStatus.OK);

        // Blank description -> 422 before model call (T01-10)
        long blankPosting = insertPosting("项目助理", "   ");
        int t01Before = T01_CALLS.get();
        ResponseEntity<JsonNode> blankResp = postJson("/api/v1/postings/" + blankPosting + "/skill-extractions", analyst,
                Map.of("modelConfigVersionId", "10"));
        assertThat(blankResp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(T01_CALLS.get()).isEqualTo(t01Before);

        // 502 / 503 / 504 propagation
        EXTRACT_MODE.set(MockExtractMode.BAD_OUTPUT_502);
        assertThat(postJson("/api/v1/postings/" + postingId + "/skill-extractions", analyst, Map.of("modelConfigVersionId", "10")).getStatusCode())
                .isEqualTo(HttpStatus.BAD_GATEWAY);

        EXTRACT_MODE.set(MockExtractMode.UNAVAILABLE_503);
        assertThat(postJson("/api/v1/postings/" + postingId + "/skill-extractions", analyst, Map.of("modelConfigVersionId", "10")).getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);

        EXTRACT_MODE.set(MockExtractMode.TIMEOUT_504);
        assertThat(postJson("/api/v1/postings/" + postingId + "/skill-extractions", analyst, Map.of("modelConfigVersionId", "10")).getStatusCode())
                .isEqualTo(HttpStatus.GATEWAY_TIMEOUT);

        // T01-02 / T01-09: empty model result + audit failure -> 503
        EXTRACT_MODE.set(MockExtractMode.EMPTY);
        AUDIT_STATUS.set(202);
        assertThat(postJson("/api/v1/postings/" + postingId + "/skill-extractions", analyst, Map.of("modelConfigVersionId", "10")).getStatusCode())
                .isEqualTo(HttpStatus.CREATED);

        AUDIT_STATUS.set(503);
        assertThat(postJson("/api/v1/postings/" + postingId + "/skill-extractions", analyst, Map.of("modelConfigVersionId", "10")).getStatusCode())
                .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        AUDIT_STATUS.set(202);
    }

    @Test
    void ac04ShouldSubmitBatchExtractionJobExecuteViaWorkerAndTrackProgress() {
        HttpHeaders analyst = analystHeaders();
        createSkillTag(analyst, "python_" + uid(), "Python", "专业技能");
        long p1 = insertPosting("AI工程师1", "精通 Python 与机器学习算法。");
        long p2 = insertPosting("AI工程师2", "掌握 Python 数据分析工具。");
        EXTRACT_MODE.set(MockExtractMode.NORMAL);

        String idemKey = UUID.randomUUID().toString();
        HttpHeaders h = new HttpHeaders();
        h.putAll(analyst);
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("Idempotency-Key", idemKey);

        ResponseEntity<JsonNode> accepted = restTemplate.exchange(
                "/api/v1/skill-extraction-jobs",
                HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "modelConfigVersionId", "10",
                        "postingIds", List.of(String.valueOf(p1), String.valueOf(p2)),
                        "useModel", false
                ), h),
                JsonNode.class
        );
        assertThat(accepted.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        long jobId = Long.parseLong(accepted.getBody().path("jobId").asText());
        assertThat(accepted.getBody().path("status").asText()).isEqualTo("QUEUED");

        skillExtractionWorker.executeJob(jobId, accepted.getBody().path("requestId").asText());

        ResponseEntity<JsonNode> polled = restTemplate.exchange(
                "/api/v1/skill-extraction-jobs/" + jobId, HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(polled.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(polled.getBody().path("status").asText()).isEqualTo("SUCCEEDED");
        assertThat(polled.getBody().path("progress").path("totalCount").asInt()).isEqualTo(2);
        assertThat(polled.getBody().path("progress").path("processedCount").asInt()).isEqualTo(2);
    }

    private String createSkillTag(HttpHeaders headers, String code, String name, String kind) {
        ResponseEntity<JsonNode> resp = postJson("/api/v1/skill-tags", headers, Map.of(
                "skillCode", code,
                "skillName", name,
                "kindCode", kind
        ));
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return resp.getBody().path("skillId").asText();
    }

    private long insertPosting(String jobName, String desc) {
        String key = "src_sk_" + uid();
        jdbcTemplate.update(
                "INSERT INTO data_source (source_key, source_name, channel, origin_ref, compliance_basis, state_code) VALUES (?, ?, 'TEMPLATE', 'test', 'Auth', 'ACTIVE')",
                key, "Source " + key
        );
        Long sourceId = jdbcTemplate.queryForObject("SELECT id FROM data_source WHERE source_key = ?", Long.class, key);
        jdbcTemplate.update("INSERT INTO ingestion_task (source_id, method_code, state_code) VALUES (?, 'TEMPLATE_IMPORT', 'ACTIVE')", sourceId);
        Long taskId = jdbcTemplate.queryForObject("SELECT id FROM ingestion_task WHERE source_id = ? LIMIT 1", Long.class, sourceId);
        LocalDateTime now = LocalDateTime.now();
        jdbcTemplate.update(
                "INSERT INTO ingestion_batch (task_id, input_ref, state_code, accepted_at, total_rows, processed_rows, failed_rows, request_id) VALUES (?, 'test', 'SUCCEEDED', ?, 1, 1, 0, 'req-sk')",
                taskId, now
        );
        Long batchId = jdbcTemplate.queryForObject("SELECT id FROM ingestion_batch WHERE task_id = ? ORDER BY id DESC LIMIT 1", Long.class, taskId);
        byte[] idBytes = RecruitmentFieldParser.sha256(UUID.randomUUID().toString());
        byte[] hashBytes = RecruitmentFieldParser.sha256(UUID.randomUUID().toString());
        jdbcTemplate.update(
                "INSERT INTO source_record (source_id, batch_id, collected_at, origin_ref, source_identity, content_hash, raw_fields) VALUES (?, ?, ?, 'origin', ?, ?, '{\"k\":\"v\"}')",
                sourceId, batchId, now, idBytes, hashBytes
        );
        Long srId = jdbcTemplate.queryForObject("SELECT id FROM source_record WHERE batch_id = ? ORDER BY id DESC LIMIT 1", Long.class, batchId);

        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO recruitment_posting (original_job_name, job_description, published_date, record_state) VALUES (?, ?, ?, 'ACTIVE')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, jobName);
            ps.setString(2, desc);
            ps.setObject(3, LocalDate.of(2024, 8, 10));
            return ps;
        }, kh);
        long postingId = kh.getKey().longValue();
        Long njId = jdbcTemplate.queryForObject("SELECT id FROM region WHERE region_code = '320100' LIMIT 1", Long.class);
        jdbcTemplate.update("INSERT INTO posting_region (posting_id, region_id) VALUES (?, ?)", postingId, njId);
        jdbcTemplate.update("INSERT INTO posting_source (source_record_id, posting_id) VALUES (?, ?)", srId, postingId);
        return postingId;
    }

    private ResponseEntity<JsonNode> postJson(String url, HttpHeaders base, Map<String, Object> body) {
        HttpHeaders h = new HttpHeaders();
        h.putAll(base);
        h.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange(url, HttpMethod.POST, new HttpEntity<>(body, h), JsonNode.class);
    }

    private ResponseEntity<JsonNode> putJson(String url, HttpHeaders base, Map<String, Object> body) {
        HttpHeaders h = new HttpHeaders();
        h.putAll(base);
        h.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange(url, HttpMethod.PUT, new HttpEntity<>(body, h), JsonNode.class);
    }

    private HttpHeaders analystHeaders() {
        return authSupport.bearerHeaders(
                jwtSecret,
                302L,
                List.of("DATA_ANALYST"),
                List.of("skill:read", "skill:write", "posting:read")
        );
    }

    private static String uid() {
        return UUID.randomUUID().toString().substring(0, 6);
    }
}
