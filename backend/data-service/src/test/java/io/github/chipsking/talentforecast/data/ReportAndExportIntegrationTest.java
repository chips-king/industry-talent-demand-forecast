package io.github.chipsking.talentforecast.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.github.chipsking.talentforecast.data.application.ReportWorker;
import io.github.chipsking.talentforecast.data.domain.TransientIngestionException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

// Implements: REQ-10, AC-10, D-05, D-08
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ReportAndExportIntegrationTest extends AbstractDataMysqlTest {

    private static HttpServer mockAiServer;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final AtomicInteger T05_CALLS = new AtomicInteger(0);
    private static final AtomicReference<String> MODEL_STATE = new AtomicReference<>("ACTIVE");
    private static final AtomicReference<String> SUMMARY_MODE = new AtomicReference<>("NORMAL");

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TestAuthSupport authSupport;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ReportWorker reportWorker;

    @Value("${app.security.jwt-secret}")
    private String jwtSecret;

    @Value("${app.security.internal-token}")
    private String internalToken;

    @BeforeAll
    static void startMockAi() throws IOException {
        mockAiServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockAiServer.createContext("/internal/v1/model-config-versions/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            String path = exchange.getRequestURI().getPath();
            String id = path.substring(path.lastIndexOf('/') + 1);
            if ("999".equals(id)) {
                sendJson(exchange, 404, "{\"errorCode\":\"MODEL_CONFIG_NOT_FOUND\",\"message\":\"不存在\"}");
                return;
            }
            sendJson(exchange, 200, "{\"modelConfigVersionId\":\"" + id + "\",\"capabilityCode\":\"REPORT_SUMMARY\",\"stateCode\":\"" + MODEL_STATE.get() + "\"}");
        });
        mockAiServer.createContext("/internal/v1/ai/report-summary", exchange -> {
            T05_CALLS.incrementAndGet();
            JsonNode req = MAPPER.readTree(exchange.getRequestBody().readAllBytes());
            String mode = SUMMARY_MODE.get();
            if ("UNAVAILABLE_503".equals(mode)) {
                sendJson(exchange, 503, "{\"errorCode\":\"LLM_UNAVAILABLE\",\"message\":\"上游模型暂不可用\"}");
                return;
            }
            if ("EMPTY".equals(mode)) {
                sendJson(exchange, 200, "{\"factIds\":[]}");
                return;
            }
            if ("OUT_OF_RANGE".equals(mode)) {
                sendJson(exchange, 502, "{\"errorCode\":\"MODEL_OUTPUT_INVALID\",\"message\":\"factId越界\"}");
                return;
            }
            String firstId = req.path("facts").get(0).path("factId").asText("F1");
            sendJson(exchange, 200, "{\"modelConfigVersionId\":\"50\",\"templateCode\":\"T-05\",\"factIds\":[\"" + firstId + "\"]}");
        });
        mockAiServer.createContext("/internal/v1/audit-events", exchange -> {
            exchange.getRequestBody().readAllBytes();
            sendJson(exchange, 202, "{}");
        });
        mockAiServer.start();
    }

    @AfterAll
    static void stopMockAi() {
        if (mockAiServer != null) {
            mockAiServer.stop(0);
        }
    }

    @DynamicPropertySource
    static void overrideAiUrl(DynamicPropertyRegistry registry) {
        String base = "http://127.0.0.1:" + mockAiServer.getAddress().getPort();
        registry.add("app.ai-service.base-url", () -> base);
        registry.add("app.user-service.base-url", () -> base);
    }

    private static void sendJson(com.sun.net.httpserver.HttpExchange ex, int status, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }

    @Test
    void t05ShouldGenerateSyncReportExportThreeFormatsAndEnforceInternalAuth() throws Exception {
        insertSampleYrdPosting("南京星河科技", "Java架构师", 2024, 20000, 30000);
        HttpHeaders analyst = analystHeaders();

        // 1) Regular sync report -> 201 SUCCEEDED, zero T-05 model calls (T05-04)
        int callsBefore = T05_CALLS.get();
        ResponseEntity<JsonNode> syncResp = postJson("/api/v1/reports", analyst, Map.of(
                "title", "2024长三角软件人才年度常规分析报告",
                "reportKind", "ANNUAL",
                "reportYear", 2024,
                "useAiSummary", false
        ));
        assertThat(syncResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(syncResp.getBody().path("stateCode").asText()).isEqualTo("SUCCEEDED");
        assertThat(T05_CALLS.get()).isEqualTo(callsBefore);
        String reportId = syncResp.getBody().path("reportId").asText();

        // 2) Export DOCX, XLSX, PDF and verify real readable content matches (AC-10 / T05-03)
        ResponseEntity<byte[]> docxResp = restTemplate.exchange(
                "/api/v1/reports/" + reportId + "/export?format=docx", HttpMethod.GET, new HttpEntity<>(analyst), byte[].class);
        assertThat(docxResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docxResp.getBody()));
             XWPFWordExtractor extractor = new XWPFWordExtractor(doc)) {
            assertThat(extractor.getText()).contains("2024长三角软件人才年度常规分析报告");
            assertThat(extractor.getText()).contains("长三角软件与信息技术服务业");
        }

        ResponseEntity<byte[]> xlsxResp = restTemplate.exchange(
                "/api/v1/reports/" + reportId + "/export?format=xlsx", HttpMethod.GET, new HttpEntity<>(analyst), byte[].class);
        assertThat(xlsxResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsxResp.getBody()))) {
            assertThat(wb.getSheet("ReportSummary").getRow(2).getCell(1).getStringCellValue())
                    .isEqualTo("2024长三角软件人才年度常规分析报告");
            assertThat(wb.getSheet("VerifiedFacts").getRow(1).getCell(0).getStringCellValue()).isEqualTo("F1");
        }

        ResponseEntity<byte[]> pdfResp = restTemplate.exchange(
                "/api/v1/reports/" + reportId + "/export?format=pdf", HttpMethod.GET, new HttpEntity<>(analyst), byte[].class);
        assertThat(pdfResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        try (PDDocument pdf = Loader.loadPDF(pdfResp.getBody())) {
            String pdfText = new PDFTextStripper().getText(pdf);
            assertThat(pdfText).contains("2024");
            assertThat(pdfText).contains("[F1]");
        }

        // 3) Internal endpoint security check for curriculum-service consumption
        ResponseEntity<JsonNode> unauthInternal = restTemplate.getForEntity("/internal/v1/reports/" + reportId, JsonNode.class);
        assertThat(unauthInternal.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        HttpHeaders intHeaders = new HttpHeaders();
        intHeaders.set("X-Internal-Token", internalToken);
        ResponseEntity<JsonNode> authInternal = restTemplate.exchange(
                "/internal/v1/reports/" + reportId, HttpMethod.GET, new HttpEntity<>(intHeaders), JsonNode.class);
        assertThat(authInternal.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(authInternal.getBody().path("reportId").asText()).isEqualTo(reportId);
    }

    @Test
    void t05ShouldHandleAsyncAiSummaryStates422_503_409ExportGuardAndFailedDiagnostics() {
        insertSampleYrdPosting("杭州云智公司", "后端研发", 2024, 15000, 22000);
        HttpHeaders analyst = analystHeaders();

        // Missing verified facts for empty year 2099 -> 422 before queuing (T05-02)
        ResponseEntity<JsonNode> noFactsResp = postJson("/api/v1/reports", analyst, Map.of(
                "title", "2099空事实报告",
                "reportKind", "ANNUAL",
                "reportYear", 2099,
                "useAiSummary", true,
                "modelConfigVersionId", "50"
        ));
        assertThat(noFactsResp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // Unavailable/unconfigured model before queuing -> 503 (T05-04)
        ResponseEntity<JsonNode> badCfgResp = postJson("/api/v1/reports", analyst, Map.of(
                "title", "无配置摘要报告",
                "reportKind", "ANNUAL",
                "reportYear", 2024,
                "useAiSummary", true,
                "modelConfigVersionId", "999"
        ));
        assertThat(badCfgResp.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);

        // Valid async AI summary -> 202 QUEUED, export blocked with 409 before completion
        SUMMARY_MODE.set("NORMAL");
        MODEL_STATE.set("ACTIVE");
        ResponseEntity<JsonNode> accepted = postJson("/api/v1/reports", analyst, Map.of(
                "title", "2024长三角AI摘要报告",
                "reportKind", "ANNUAL",
                "reportYear", 2024,
                "useAiSummary", true,
                "modelConfigVersionId", "50"
        ));
        assertThat(accepted.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        long reportId = Long.parseLong(accepted.getBody().path("reportId").asText());
        assertThat(accepted.getBody().path("stateCode").asText()).isEqualTo("QUEUED");

        ResponseEntity<byte[]> exportWhileQueued = restTemplate.exchange(
                "/api/v1/reports/" + reportId + "/export?format=docx", HttpMethod.GET, new HttpEntity<>(analyst), byte[].class);
        assertThat(exportWhileQueued.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // Execute worker -> SUCCEEDED
        reportWorker.executeReport(reportId, "req-rpt-1");
        ResponseEntity<JsonNode> done = restTemplate.exchange(
                "/api/v1/reports/" + reportId, HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(done.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(done.getBody().path("stateCode").asText()).isEqualTo("SUCCEEDED");
        assertThat(done.getBody().path("reportContent").asText()).contains("AI 精选核验摘要");

        // Empty AI factIds during async execution -> state_code = 'FAILED' (T05-02)
        SUMMARY_MODE.set("EMPTY");
        ResponseEntity<JsonNode> emptyAccepted = postJson("/api/v1/reports", analyst, Map.of(
                "title", "空摘要诊断测试",
                "reportKind", "ANNUAL",
                "reportYear", 2024,
                "useAiSummary", true,
                "modelConfigVersionId", "50"
        ));
        long emptyRptId = Long.parseLong(emptyAccepted.getBody().path("reportId").asText());
        reportWorker.executeReport(emptyRptId, "req-rpt-2");

        ResponseEntity<JsonNode> failedReport = restTemplate.exchange(
                "/api/v1/reports/" + emptyRptId, HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(failedReport.getBody().path("stateCode").asText()).isEqualTo("FAILED");
        assertThat(failedReport.getBody().path("failureReason").asText()).contains("空事实集合");

        ResponseEntity<byte[]> exportFailed = restTemplate.exchange(
                "/api/v1/reports/" + emptyRptId + "/export?format=pdf", HttpMethod.GET, new HttpEntity<>(analyst), byte[].class);
        assertThat(exportFailed.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // enableAiSummary (plan.md canonical field) + Idempotency-Key + 503 rollback to QUEUED retry (D-05 / D-08)
        String idemKey = "rpt-idem-" + UUID.randomUUID();
        HttpHeaders idemHeaders = new HttpHeaders();
        idemHeaders.putAll(analyst);
        idemHeaders.setContentType(MediaType.APPLICATION_JSON);
        idemHeaders.set("Idempotency-Key", idemKey);

        Map<String, Object> aiReq = Map.of(
                "title", "2024长三角AI摘要契约与重试测试报告",
                "reportKind", "ANNUAL",
                "reportYear", 2024,
                "enableAiSummary", true,
                "modelConfigVersionId", "50"
        );
        ResponseEntity<JsonNode> firstIdemResp = restTemplate.exchange(
                "/api/v1/reports", HttpMethod.POST, new HttpEntity<>(aiReq, idemHeaders), JsonNode.class);
        assertThat(firstIdemResp.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        long retryRptId = Long.parseLong(firstIdemResp.getBody().path("reportId").asText());

        ResponseEntity<JsonNode> replayIdemResp = restTemplate.exchange(
                "/api/v1/reports", HttpMethod.POST, new HttpEntity<>(aiReq, idemHeaders), JsonNode.class);
        assertThat(replayIdemResp.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(replayIdemResp.getBody().path("reportId").asText()).isEqualTo(String.valueOf(retryRptId));

        assertThat(restTemplate.exchange(
                "/api/v1/reports", HttpMethod.POST,
                new HttpEntity<>(Map.of("title", "篡改参数测试", "reportKind", "ANNUAL", "reportYear", 2024, "enableAiSummary", false), idemHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        SUMMARY_MODE.set("UNAVAILABLE_503");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> reportWorker.executeReport(retryRptId, "req-rpt-503"))
                .isInstanceOf(TransientIngestionException.class);
        ResponseEntity<JsonNode> queuedAfter503 = restTemplate.exchange(
                "/api/v1/reports/" + retryRptId, HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(queuedAfter503.getBody().path("stateCode").asText()).isEqualTo("QUEUED");

        SUMMARY_MODE.set("NORMAL");
        reportWorker.executeReport(retryRptId, "req-rpt-503-retry");
        ResponseEntity<JsonNode> succeededAfterRetry = restTemplate.exchange(
                "/api/v1/reports/" + retryRptId, HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(succeededAfterRetry.getBody().path("stateCode").asText()).isEqualTo("SUCCEEDED");
    }

    private void insertSampleYrdPosting(String entName, String jobName, int year, int sMin, int sMax) {
        String fullEnt = entName + "_" + UUID.randomUUID().toString().substring(0, 5);
        jdbcTemplate.update(
                "INSERT INTO enterprise (enterprise_name, identity_basis, industry_code, state_code) VALUES (?, 'Test', 'IT_SERVICE', 'ACTIVE')",
                fullEnt);
        Long entId = jdbcTemplate.queryForObject("SELECT id FROM enterprise WHERE enterprise_name = ?", Long.class, fullEnt);
        jdbcTemplate.update("INSERT INTO standard_job (job_name, classification_code, state_code) VALUES (?, 'IT', 'ACTIVE')",
                jobName + "_" + UUID.randomUUID().toString().substring(0, 5));
        Long stdJobId = jdbcTemplate.queryForObject("SELECT id FROM standard_job ORDER BY id DESC LIMIT 1", Long.class);
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO recruitment_posting (enterprise_id, standard_job_id, original_job_name, published_date, record_state, salary_min, salary_max) VALUES (?, ?, ?, ?, 'ACTIVE', ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, entId);
            ps.setLong(2, stdJobId);
            ps.setString(3, jobName);
            ps.setObject(4, LocalDate.of(year, 7, 15));
            ps.setInt(5, sMin);
            ps.setInt(6, sMax);
            return ps;
        }, kh);
        long pid = kh.getKey().longValue();
        Long njId = jdbcTemplate.queryForObject("SELECT id FROM region WHERE region_code = '320100' LIMIT 1", Long.class);
        jdbcTemplate.update("INSERT INTO posting_region (posting_id, region_id) VALUES (?, ?)", pid, njId);
    }

    private ResponseEntity<JsonNode> postJson(String url, HttpHeaders base, Map<String, Object> body) {
        HttpHeaders h = new HttpHeaders();
        h.putAll(base);
        h.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange(url, HttpMethod.POST, new HttpEntity<>(body, h), JsonNode.class);
    }

    private HttpHeaders analystHeaders() {
        return authSupport.bearerHeaders(jwtSecret, 306L, List.of("DATA_ANALYST"),
                List.of("report:read", "report:write", "report:export"));
    }
}
