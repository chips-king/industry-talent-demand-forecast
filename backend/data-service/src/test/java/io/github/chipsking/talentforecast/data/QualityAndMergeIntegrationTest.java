package io.github.chipsking.talentforecast.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import io.github.chipsking.talentforecast.data.domain.RecruitmentFieldParser;
import io.github.chipsking.talentforecast.data.infrastructure.mq.CrossServiceAuditPublisher;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

// Implements: REQ-02, AC-02
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class QualityAndMergeIntegrationTest extends AbstractDataMysqlTest {

    private static HttpServer mockUserConfigServer;
    private static final AtomicReference<String> DEDUCTION_RULES_JSON = new AtomicReference<>(
            "{\"base\":100,\"missing_required\":20,\"missing_salary\":10,\"duplicate_record\":30,\"format_anomaly\":15,\"min\":0}"
    );

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TestAuthSupport authSupport;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    private CrossServiceAuditPublisher auditPublisher;

    @Value("${app.security.jwt-secret}")
    private String jwtSecret;

    @BeforeAll
    static void startMockUserServer() throws IOException {
        mockUserConfigServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockUserConfigServer.createContext("/internal/v1/system-configs/quality.score.deduction_rules", exchange -> {
            String rules = DEDUCTION_RULES_JSON.get();
            String body = "{\"configKey\":\"quality.score.deduction_rules\",\"configValue\":"
                    + "\"" + rules.replace("\"", "\\\"") + "\"}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        mockUserConfigServer.createContext("/internal/v1/audit-events", exchange -> {
            exchange.sendResponseHeaders(202, -1);
            exchange.close();
        });
        mockUserConfigServer.start();
    }

    @AfterAll
    static void stopMockUserServer() {
        if (mockUserConfigServer != null) {
            mockUserConfigServer.stop(0);
        }
    }

    @DynamicPropertySource
    static void overrideUserServiceUrl(DynamicPropertyRegistry registry) {
        registry.add("app.user-service.base-url",
                () -> "http://127.0.0.1:" + mockUserConfigServer.getAddress().getPort());
    }

    @Test
    void ac02ShouldComputeAndRecalculateDeductionScoreFromSystemConfigAndChainPrecedingEvent() {
        DEDUCTION_RULES_JSON.set(
                "{\"base\":100,\"missing_required\":20,\"missing_salary\":10,\"duplicate_record\":30,\"format_anomaly\":15,\"min\":0}"
        );
        FixturePosting p = insertTestPosting("南京智软科技有限公司", "Java后端工程师", null, null,
                "负责Spring Boot微服务研发", "{\"岗位\":\"Java后端工程师\"}", "docs/samples/test.xlsx#row2");

        HttpHeaders analyst = analystHeaders();
        ResponseEntity<JsonNode> firstEval = postJson("/api/v1/quality-events", analyst, Map.of(
                "sourceRecordId", String.valueOf(p.sourceRecordId()),
                "postingId", String.valueOf(p.postingId()),
                "eventType", "QUALITY_CHECK",
                "ruleCode", "SCORE_EVALUATION"
        ));
        assertThat(firstEval.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(firstEval.getBody().path("score").decimalValue()).isEqualByComparingTo("90");
        assertThat(firstEval.getBody().path("basis").asText()).contains("MISSING_SALARY");
        String firstEventId = firstEval.getBody().path("eventId").asText();

        // Update configurable deduction rule in user-service (missing_salary: 10 -> 35) and recalculate
        DEDUCTION_RULES_JSON.set(
                "{\"base\":100,\"missing_required\":20,\"missing_salary\":35,\"duplicate_record\":30,\"format_anomaly\":15,\"min\":0}"
        );
        ResponseEntity<JsonNode> recalcEval = postJson("/api/v1/quality-events", analyst, Map.of(
                "sourceRecordId", String.valueOf(p.sourceRecordId()),
                "postingId", String.valueOf(p.postingId()),
                "precedingEventId", firstEventId,
                "eventType", "QUALITY_CHECK",
                "ruleCode", "SCORE_EVALUATION"
        ));
        assertThat(recalcEval.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(recalcEval.getBody().path("precedingEventId").asText()).isEqualTo(firstEventId);
        assertThat(recalcEval.getBody().path("score").decimalValue()).isEqualByComparingTo("65");

        // Record manual handling event chained to recalcEval
        String recalcId = recalcEval.getBody().path("eventId").asText();
        ResponseEntity<JsonNode> resolved = postJson("/api/v1/quality-events", analyst, Map.of(
                "sourceRecordId", String.valueOf(p.sourceRecordId()),
                "postingId", String.valueOf(p.postingId()),
                "precedingEventId", recalcId,
                "ruleCode", "MISSING_SALARY",
                "eventType", "RESOLVED",
                "basis", "已向企业核实补充薪资区间说明"
        ));
        assertThat(resolved.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(resolved.getBody().path("precedingEventId").asText()).isEqualTo(recalcId);

        ResponseEntity<JsonNode> listResp = restTemplate.exchange(
                "/api/v1/quality-events?postingId=" + p.postingId(),
                HttpMethod.GET,
                new HttpEntity<>(analyst),
                JsonNode.class
        );
        assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResp.getBody().path("items").size()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void ac02ShouldLeaveScoreNullWithExplicitBasisWhenEvidenceIsInsufficient() {
        FixturePosting emptySourcePosting = insertTestPosting("杭州空依据科技", "测试工程师", 10000, 15000,
                "常规测试工作", "{}", "");

        ResponseEntity<JsonNode> evalResp = postJson("/api/v1/quality-events", analystHeaders(), Map.of(
                "sourceRecordId", String.valueOf(emptySourcePosting.sourceRecordId()),
                "postingId", String.valueOf(emptySourcePosting.postingId()),
                "eventType", "QUALITY_CHECK",
                "ruleCode", "SCORE_EVALUATION"
        ));
        assertThat(evalResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(evalResp.getBody().path("score").isNull()).isTrue();
        assertThat(evalResp.getBody().path("basis").asText()).contains("缺少");

        Long eventId = Long.parseLong(evalResp.getBody().path("eventId").asText());
        Object sqlScore = jdbcTemplate.queryForObject("SELECT score FROM quality_event WHERE id = ?", Object.class, eventId);
        assertThat(sqlScore).isNull();
    }

    @Test
    void ac02ShouldMergeDuplicatePostingsPreserveSourcesAndRejectConflict409() {
        FixturePosting p1 = insertTestPosting("苏州云数科技有限公司", "全栈开发工程师", 15000, 22000,
                "Vue与Java全栈开发", "{\"岗位\":\"全栈开发工程师\"}", "api://zhaopin/1001");
        FixturePosting p2 = insertTestPosting("苏州云数科技有限公司", "全栈开发工程师", 15000, 22000,
                "Vue与Java全栈开发", "{\"岗位\":\"全栈开发工程师\"}", "excel://cnopen/row88");

        HttpHeaders analyst = analystHeaders();
        // Verify duplicate detection recognizes active duplicate pair
        ResponseEntity<JsonNode> dupEval = postJson("/api/v1/quality-events", analyst, Map.of(
                "sourceRecordId", String.valueOf(p1.sourceRecordId()),
                "postingId", String.valueOf(p1.postingId()),
                "eventType", "QUALITY_CHECK",
                "ruleCode", "SCORE_EVALUATION"
        ));
        assertThat(dupEval.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(dupEval.getBody().path("basis").asText()).contains("DUPLICATE_RECORD");
        assertThat(dupEval.getBody().path("score").decimalValue()).isEqualByComparingTo("70");

        // Merge p2 into p1
        ResponseEntity<JsonNode> mergeResp = postJson("/api/v1/posting-merge-reviews", analyst, Map.of(
                "candidatePostingId", String.valueOf(p2.postingId()),
                "targetPostingId", String.valueOf(p1.postingId()),
                "decisionCode", "MERGE",
                "evidence", Map.of("reason", "同企业同岗位同日期多来源重复发布", "confidence", 0.96)
        ));
        assertThat(mergeResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(mergeResp.getBody().path("decisionCode").asText()).isEqualTo("MERGE");

        String candidateState = jdbcTemplate.queryForObject(
                "SELECT record_state FROM recruitment_posting WHERE id = ?", String.class, p2.postingId());
        Long mergedInto = jdbcTemplate.queryForObject(
                "SELECT merged_into_id FROM recruitment_posting WHERE id = ?", Long.class, p2.postingId());
        assertThat(candidateState).isEqualTo("MERGED");
        assertThat(mergedInto).isEqualTo(p1.postingId());

        // Cross-service audit event published
        verify(auditPublisher, atLeastOnce()).publish(
                anyLong(), eq("POSTING_MERGE_REVIEW"), anyString(), eq("SUCCESS"), anyString(), anyBoolean());

        // Target posting's source provenance retains BOTH api://zhaopin/1001 and excel://cnopen/row88
        ResponseEntity<JsonNode> sourcesResp = restTemplate.exchange(
                "/api/v1/postings/" + p1.postingId() + "/sources",
                HttpMethod.GET,
                new HttpEntity<>(analyst),
                JsonNode.class
        );
        assertThat(sourcesResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(sourcesResp.getBody().path("sources").size()).isEqualTo(2);

        // Concurrent/repeat attempt to merge already-merged candidate OR merge into merged target -> 409 CONFLICT
        ResponseEntity<JsonNode> conflictResp = postJson("/api/v1/posting-merge-reviews", analyst, Map.of(
                "candidatePostingId", String.valueOf(p2.postingId()),
                "targetPostingId", String.valueOf(p1.postingId()),
                "decisionCode", "MERGE",
                "evidence", Map.of("reason", "重复并发合并")
        ));
        assertThat(conflictResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    private FixturePosting insertTestPosting(String enterpriseName,
                                             String jobName,
                                             Integer salaryMin,
                                             Integer salaryMax,
                                             String description,
                                             String rawFieldsJson,
                                             String originRef) {
        String key = "src_" + UUID.randomUUID().toString().substring(0, 8);
        jdbcTemplate.update(
                "INSERT INTO data_source (source_key, source_name, channel, origin_ref, compliance_basis, state_code) VALUES (?, ?, 'TEMPLATE', ?, 'Authorized', 'ACTIVE')",
                key, "Source " + key, originRef.isEmpty() ? "empty" : originRef
        );
        Long sourceId = jdbcTemplate.queryForObject(
                "SELECT id FROM data_source WHERE source_key = ?", Long.class, key);
        jdbcTemplate.update(
                "INSERT INTO ingestion_task (source_id, method_code, state_code) VALUES (?, 'TEMPLATE_IMPORT', 'ACTIVE')",
                sourceId
        );
        Long taskId = jdbcTemplate.queryForObject(
                "SELECT id FROM ingestion_task WHERE source_id = ? LIMIT 1", Long.class, sourceId);
        LocalDateTime now = LocalDateTime.now();
        jdbcTemplate.update(
                "INSERT INTO ingestion_batch (task_id, input_ref, state_code, accepted_at, total_rows, processed_rows, failed_rows, request_id) VALUES (?, 'test', 'SUCCEEDED', ?, 1, 1, 0, 'req-test')",
                taskId, now
        );
        Long batchId = jdbcTemplate.queryForObject(
                "SELECT id FROM ingestion_batch WHERE task_id = ? ORDER BY id DESC LIMIT 1", Long.class, taskId);

        byte[] idBytes = RecruitmentFieldParser.sha256(UUID.randomUUID().toString());
        byte[] hashBytes = RecruitmentFieldParser.sha256(UUID.randomUUID().toString());
        jdbcTemplate.update(
                "INSERT INTO source_record (source_id, batch_id, collected_at, origin_ref, source_identity, content_hash, raw_fields) VALUES (?, ?, ?, ?, ?, ?, ?)",
                sourceId, batchId, now, originRef, idBytes, hashBytes, rawFieldsJson
        );
        Long sourceRecordId = jdbcTemplate.queryForObject(
                "SELECT id FROM source_record WHERE batch_id = ? ORDER BY id DESC LIMIT 1", Long.class, batchId);

        Long entId = jdbcTemplate.query(
                "SELECT id FROM enterprise WHERE enterprise_name = ? LIMIT 1",
                rs -> rs.next() ? rs.getLong(1) : null,
                enterpriseName
        );
        if (entId == null) {
            jdbcTemplate.update(
                    "INSERT INTO enterprise (enterprise_name, identity_basis, industry_code, state_code) VALUES (?, 'Test', 'IT_SERVICE', 'ACTIVE')",
                    enterpriseName
            );
            entId = jdbcTemplate.queryForObject("SELECT id FROM enterprise WHERE enterprise_name = ? LIMIT 1", Long.class, enterpriseName);
        }

        LocalDate pubDate = LocalDate.of(2024, 7, 15);
        org.springframework.jdbc.support.KeyHolder keyHolder = new org.springframework.jdbc.support.GeneratedKeyHolder();
        Long finalEntId = entId;
        jdbcTemplate.update(con -> {
            java.sql.PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO recruitment_posting (enterprise_id, original_job_name, job_description, salary_text, published_date, record_state, salary_min, salary_max, education_code, experience_code) " +
                            "VALUES (?, ?, ?, '15-22K', ?, 'ACTIVE', ?, ?, 'BACHELOR', '1_3_YEARS')",
                    java.sql.Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, finalEntId);
            ps.setString(2, jobName);
            ps.setString(3, description);
            ps.setObject(4, pubDate);
            if (salaryMin == null) ps.setNull(5, java.sql.Types.INTEGER); else ps.setInt(5, salaryMin);
            if (salaryMax == null) ps.setNull(6, java.sql.Types.INTEGER); else ps.setInt(6, salaryMax);
            return ps;
        }, keyHolder);
        Long postingId = keyHolder.getKey().longValue();
        Long njRegionId = jdbcTemplate.queryForObject("SELECT id FROM region WHERE region_code = '320100' LIMIT 1", Long.class);
        jdbcTemplate.update("INSERT INTO posting_region (posting_id, region_id) VALUES (?, ?)", postingId, njRegionId);
        jdbcTemplate.update("INSERT INTO posting_source (source_record_id, posting_id) VALUES (?, ?)", sourceRecordId, postingId);

        return new FixturePosting(sourceRecordId, postingId);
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
                301L,
                List.of("DATA_ANALYST"),
                List.of("quality:read", "quality:write", "posting:read", "posting:merge")
        );
    }

    private record FixturePosting(long sourceRecordId, long postingId) {
    }
}
