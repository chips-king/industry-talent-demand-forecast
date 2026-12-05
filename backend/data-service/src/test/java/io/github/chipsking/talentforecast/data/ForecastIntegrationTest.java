package io.github.chipsking.talentforecast.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.github.chipsking.talentforecast.data.application.ForecastWorker;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Implements: REQ-05, AC-05, D-05
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ForecastIntegrationTest extends AbstractDataMysqlTest {

    private static HttpServer mockServer;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TestAuthSupport authSupport;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ForecastWorker forecastWorker;

    @Value("${app.security.jwt-secret}")
    private String jwtSecret;

    @BeforeAll
    static void startMockServers() throws IOException {
        mockServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockServer.createContext("/internal/v1/system-configs/forecast.min_periods", exchange -> {
            exchange.getRequestBody().readAllBytes();
            sendJson(exchange, 200, "{\"configKey\":\"forecast.min_periods\",\"configValue\":\"3\"}");
        });
        mockServer.createContext("/internal/v1/system-configs/forecast.alert.mom_change_threshold", exchange -> {
            exchange.getRequestBody().readAllBytes();
            sendJson(exchange, 200, "{\"configKey\":\"forecast.alert.mom_change_threshold\",\"configValue\":\"0.20\"}");
        });
        mockServer.createContext("/internal/v1/audit-events", exchange -> {
            exchange.getRequestBody().readAllBytes();
            sendJson(exchange, 202, "{}");
        });
        mockServer.createContext("/internal/v1/ai/forecast", exchange -> {
            JsonNode req = MAPPER.readTree(exchange.getRequestBody().readAllBytes());
            int horizon = req.path("horizonMonths").asInt(1);
            BigDecimal threshold = req.has("momAlertThreshold") ? req.get("momAlertThreshold").decimalValue() : new BigDecimal("0.20");
            List<Map<String, Object>> outSeries = new ArrayList<>();
            for (JsonNode s : req.path("seriesList")) {
                List<Double> ys = new ArrayList<>();
                List<String> ms = new ArrayList<>();
                for (JsonNode o : s.path("observations")) {
                    ms.add(o.path("month").asText());
                    ys.add(o.path("value").asDouble());
                }
                List<Map<String, Object>> pts = olsPredict(ms, ys, horizon, threshold);
                outSeries.add(Map.of(
                        "dimensionKey", s.path("dimensionKey").asText(),
                        "standardJobId", s.path("standardJobId").isNull() ? "" : s.path("standardJobId").asText(),
                        "skillId", s.path("skillId").isNull() ? "" : s.path("skillId").asText(),
                        "regionId", s.path("regionId").isNull() ? "" : s.path("regionId").asText(),
                        "points", pts
                ));
            }
            sendJson(exchange, 200, MAPPER.writeValueAsString(Map.of("modelKey", "LINEAR_TREND", "series", outSeries)));
        });
        mockServer.createContext("/internal/v1/ai/forecast-evaluate", exchange -> {
            JsonNode req = MAPPER.readTree(exchange.getRequestBody().readAllBytes());
            int pairs = 0;
            BigDecimal absSum = BigDecimal.ZERO;
            for (JsonNode s : req.path("seriesList")) {
                List<String> ms = new ArrayList<>();
                List<Double> ys = new ArrayList<>();
                for (JsonNode o : s.path("trainObservations")) {
                    ms.add(o.path("month").asText());
                    ys.add(o.path("value").asDouble());
                }
                if (ys.isEmpty() || !s.path("holdoutActuals").isArray() || s.path("holdoutActuals").isEmpty()) {
                    continue;
                }
                List<Map<String, Object>> preds = olsPredict(ms, ys, 1, new BigDecimal("0.20"));
                String predMonth = String.valueOf(preds.get(0).get("month"));
                BigDecimal predVal = (BigDecimal) preds.get(0).get("predictedValue");
                for (JsonNode h : s.path("holdoutActuals")) {
                    if (predMonth.equals(h.path("month").asText())) {
                        absSum = absSum.add(predVal.subtract(BigDecimal.valueOf(h.path("value").asDouble())).abs());
                        pairs++;
                    }
                }
            }
            if (pairs == 0) {
                sendJson(exchange, 200, "{\"pairCount\":0,\"mae\":null,\"basisNote\":\"无有效留出配对\"}");
            } else {
                BigDecimal mae = absSum.divide(BigDecimal.valueOf(pairs), 6, RoundingMode.HALF_UP);
                sendJson(exchange, 200, "{\"pairCount\":" + pairs + ",\"mae\":" + mae + ",\"basisNote\":\"holdout paired\"}");
            }
        });
        mockServer.start();
    }

    @AfterAll
    static void stopMockServers() {
        if (mockServer != null) {
            mockServer.stop(0);
        }
    }

    @DynamicPropertySource
    static void overrideUrls(DynamicPropertyRegistry registry) {
        String base = "http://127.0.0.1:" + mockServer.getAddress().getPort();
        registry.add("app.user-service.base-url", () -> base);
        registry.add("app.ai-service.base-url", () -> base);
    }

    private static List<Map<String, Object>> olsPredict(List<String> ms, List<Double> ys, int horizon, BigDecimal threshold) {
        int n = ys.size();
        double meanT = (n - 1) / 2.0;
        double meanY = ys.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double num = 0, den = 0;
        for (int i = 0; i < n; i++) {
            num += (i - meanT) * (ys.get(i) - meanY);
            den += (i - meanT) * (i - meanT);
        }
        double slope = den == 0 ? 0.0 : num / den;
        double intercept = meanY - slope * meanT;
        YearMonth lastM = YearMonth.parse(ms.get(n - 1));
        double lastY = ys.get(n - 1);
        BigDecimal lastDec = BigDecimal.valueOf(lastY).setScale(2, RoundingMode.HALF_UP);
        List<Map<String, Object>> pts = new ArrayList<>();
        for (int k = 1; k <= horizon; k++) {
            YearMonth tm = lastM.plusMonths(k);
            BigDecimal pred = BigDecimal.valueOf(Math.max(0.0, intercept + slope * (n - 1 + k))).setScale(2, RoundingMode.HALF_UP);
            BigDecimal rate = lastY > 0 ? pred.subtract(lastDec).divide(lastDec, 4, RoundingMode.HALF_UP) : BigDecimal.ZERO;
            String alert = rate.compareTo(threshold) > 0 ? "SURGE" : (rate.compareTo(threshold.negate()) < 0 ? "DROP" : null);
            Map<String, Object> pt = new java.util.LinkedHashMap<>();
            pt.put("month", tm.toString());
            pt.put("periodStart", tm.atDay(1).toString());
            pt.put("periodEnd", tm.atEndOfMonth().toString());
            pt.put("predictedValue", pred);
            pt.put("alertCode", alert);
            pt.put("alertBasis", Map.of("ruleVersion", "1.0.0", "lastObservedValue", lastDec, "changeRate", rate));
            pts.add(pt);
        }
        return pts;
    }

    private static void sendJson(com.sun.net.httpserver.HttpExchange ex, int code, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json;charset=UTF-8");
        ex.sendResponseHeaders(code, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }

    @Test
    void t04ShouldFailFast422OnShortOrGappedSeriesAndCompleteFiveMonthForecastPlusHoldoutMae() {
        String jobName = "AI算法研发_" + UUID.randomUUID().toString().substring(0, 6);
        jdbcTemplate.update("INSERT INTO standard_job (job_name, classification_code, state_code) VALUES (?, 'AI', 'ACTIVE')", jobName);
        Long stdJobId = jdbcTemplate.queryForObject("SELECT id FROM standard_job WHERE job_name = ?", Long.class, jobName);
        Long njId = jdbcTemplate.queryForObject("SELECT id FROM region WHERE region_code = '320100'", Long.class);

        // 1) Short series (< 3 months) -> 422 BEFORE queuing
        insertMonthlyPostings(stdJobId, njId, LocalDate.of(2024, 5, 9), 2);
        insertMonthlyPostings(stdJobId, njId, LocalDate.of(2024, 6, 15), 4);
        HttpHeaders analyst = analystHeaders();
        ResponseEntity<JsonNode> shortResp = postJson("/api/v1/forecast-runs", analyst, Map.of(
                "modelConfigVersionId", "1", "groupBy", "AGGREGATE", "standardJobId", String.valueOf(stdJobId)));
        assertThat(shortResp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // 2) Gap month (2024-08 without 2024-07) -> 422 BEFORE queuing
        insertMonthlyPostings(stdJobId, njId, LocalDate.of(2024, 8, 10), 8);
        ResponseEntity<JsonNode> gappedResp = postJson("/api/v1/forecast-runs", analyst, Map.of(
                "modelConfigVersionId", "1", "groupBy", "AGGREGATE", "standardJobId", String.valueOf(stdJobId)));
        assertThat(gappedResp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // 3) Fill 2024-07 & 2024-09 (2024-05-09 .. 2024-09-28 continuous 5 months: 2, 4, 6, 8, 10)
        insertMonthlyPostings(stdJobId, njId, LocalDate.of(2024, 7, 12), 6);
        insertMonthlyPostings(stdJobId, njId, LocalDate.of(2024, 9, 28), 10);

        String idemKey = UUID.randomUUID().toString();
        ResponseEntity<JsonNode> accepted = postJsonWithIdem("/api/v1/forecast-runs", analyst, idemKey, Map.of(
                "modelConfigVersionId", "1",
                "groupBy", "STANDARD_JOB",
                "standardJobId", String.valueOf(stdJobId),
                "horizonMonths", 2
        ));
        assertThat(accepted.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        long runId = Long.parseLong(accepted.getBody().path("jobId").asText());

        // Execute worker & verify results + boundary dates + SURGE alert (2024-11 pred=14 vs 2024-09=10 -> +40% > 20%)
        forecastWorker.executeRun(runId, accepted.getBody().path("requestId").asText());

        ResponseEntity<JsonNode> resultsResp = restTemplate.exchange(
                "/api/v1/forecast-runs/" + runId + "/results", HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(resultsResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resultsResp.getBody().path("inputScope").path("observedStartDate").asText()).isEqualTo("2024-05-09");
        assertThat(resultsResp.getBody().path("inputScope").path("observedEndDate").asText()).isEqualTo("2024-09-28");
        JsonNode results = resultsResp.getBody().path("results");
        assertThat(results.size()).isEqualTo(2);
        assertThat(results.get(0).path("metricValue").decimalValue()).isEqualByComparingTo("12.00");
        assertThat(results.get(0).path("rankNo").asInt()).isEqualTo(1);
        assertThat(results.get(1).path("metricValue").decimalValue()).isEqualByComparingTo("14.00");
        assertThat(results.get(1).path("alertCode").asText()).isEqualTo("SURGE");

        // 4) Holdout evaluation: train 2024-05..2024-08 (2,4,6,8 -> pred 2024-09=10), holdout 2024-09=10 -> MAE=0
        ResponseEntity<JsonNode> evalResp = postJson("/api/v1/forecast-runs/" + runId + "/evaluations", analyst, Map.of(
                "cutoffMonth", "2024-08",
                "holdoutMonth", "2024-09"
        ));
        assertThat(evalResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(evalResp.getBody().path("metricValue").decimalValue()).isEqualByComparingTo("0.000000");

        // 5) Holdout month with no observations -> metricValue NULL
        ResponseEntity<JsonNode> emptyEvalResp = postJson("/api/v1/forecast-runs/" + runId + "/evaluations", analyst, Map.of(
                "cutoffMonth", "2024-09",
                "holdoutMonth", "2024-12"
        ));
        assertThat(emptyEvalResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(emptyEvalResp.getBody().path("metricValue").isNull()).isTrue();

        // 6) Results pagination (limit=1 + cursor) & range filter (range=2024-11)
        ResponseEntity<JsonNode> page1 = restTemplate.exchange(
                "/api/v1/forecast-runs/" + runId + "/results?limit=1", HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(page1.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page1.getBody().path("results").size()).isEqualTo(1);
        String nextCursor = page1.getBody().path("nextCursor").asText();
        assertThat(nextCursor).isNotBlank();

        ResponseEntity<JsonNode> page2 = restTemplate.exchange(
                "/api/v1/forecast-runs/" + runId + "/results?limit=1&cursor=" + nextCursor,
                HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(page2.getBody().path("results").size()).isEqualTo(1);
        assertThat(page2.getBody().path("results").get(0).path("periodStart").asText()).isEqualTo("2024-11-01");

        ResponseEntity<JsonNode> ranged = restTemplate.exchange(
                "/api/v1/forecast-runs/" + runId + "/results?range=2024-11", HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(ranged.getBody().path("results").size()).isEqualTo(1);
        assertThat(ranged.getBody().path("results").get(0).path("periodStart").asText()).isEqualTo("2024-11-01");

        // 7) Verify SKILL and REGION dimensions work cleanly for multi-dimensional AC-05 forecasts
        String skillCode = "SK_FC_" + UUID.randomUUID().toString().substring(0, 6);
        jdbcTemplate.update("INSERT INTO skill_tag (skill_code, skill_name, kind_code, state_code) VALUES (?, 'Spring AI', 'DEV_TOOL', 'ACTIVE')",
                skillCode.getBytes(StandardCharsets.UTF_8));
        Long skillId = jdbcTemplate.queryForObject("SELECT id FROM skill_tag WHERE skill_code = ?", Long.class,
                skillCode.getBytes(StandardCharsets.UTF_8));
        jdbcTemplate.update(
                "INSERT INTO posting_skill (posting_id, skill_id, evidence, state_code) " +
                        "SELECT id, ?, '人工确认 Spring AI 技能', 'MANUAL_CONFIRMED' FROM recruitment_posting WHERE standard_job_id = ?",
                skillId, stdJobId);

        ResponseEntity<JsonNode> skillAccepted = postJson("/api/v1/forecast-runs", analyst, Map.of(
                "modelConfigVersionId", "1", "groupBy", "SKILL", "standardJobId", String.valueOf(stdJobId), "horizonMonths", 1));
        assertThat(skillAccepted.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        long skillRunId = Long.parseLong(skillAccepted.getBody().path("jobId").asText());
        forecastWorker.executeRun(skillRunId, skillAccepted.getBody().path("requestId").asText());
        ResponseEntity<JsonNode> skillResults = restTemplate.exchange(
                "/api/v1/forecast-runs/" + skillRunId + "/results", HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(skillResults.getBody().path("results").size()).isGreaterThanOrEqualTo(1);
        assertThat(skillResults.getBody().path("results").get(0).path("skillId").asText()).isEqualTo(String.valueOf(skillId));

        ResponseEntity<JsonNode> regionAccepted = postJson("/api/v1/forecast-runs", analyst, Map.of(
                "modelConfigVersionId", "1", "groupBy", "REGION", "standardJobId", String.valueOf(stdJobId), "horizonMonths", 1));
        assertThat(regionAccepted.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        long regionRunId = Long.parseLong(regionAccepted.getBody().path("jobId").asText());
        forecastWorker.executeRun(regionRunId, regionAccepted.getBody().path("requestId").asText());
        ResponseEntity<JsonNode> regionResults = restTemplate.exchange(
                "/api/v1/forecast-runs/" + regionRunId + "/results", HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(regionResults.getBody().path("results").size()).isGreaterThanOrEqualTo(1);
        assertThat(regionResults.getBody().path("results").get(0).path("regionName").asText()).isEqualTo("江苏省");
    }

    private void insertMonthlyPostings(long stdJobId, long regionId, LocalDate pubDate, int count) {
        for (int i = 0; i < count; i++) {
            org.springframework.jdbc.support.KeyHolder kh = new org.springframework.jdbc.support.GeneratedKeyHolder();
            jdbcTemplate.update(con -> {
                java.sql.PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO recruitment_posting (standard_job_id, original_job_name, published_date, record_state) VALUES (?, 'AI Engineer', ?, 'ACTIVE')",
                        java.sql.Statement.RETURN_GENERATED_KEYS
                );
                ps.setLong(1, stdJobId);
                ps.setObject(2, pubDate);
                return ps;
            }, kh);
            long pid = kh.getKey().longValue();
            jdbcTemplate.update("INSERT INTO posting_region (posting_id, region_id) VALUES (?, ?)", pid, regionId);
        }
    }

    private ResponseEntity<JsonNode> postJson(String url, HttpHeaders base, Map<String, Object> body) {
        HttpHeaders h = new HttpHeaders();
        h.putAll(base);
        h.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange(url, HttpMethod.POST, new HttpEntity<>(body, h), JsonNode.class);
    }

    private ResponseEntity<JsonNode> postJsonWithIdem(String url, HttpHeaders base, String idemKey, Map<String, Object> body) {
        HttpHeaders h = new HttpHeaders();
        h.putAll(base);
        h.setContentType(MediaType.APPLICATION_JSON);
        h.set("Idempotency-Key", idemKey);
        return restTemplate.exchange(url, HttpMethod.POST, new HttpEntity<>(body, h), JsonNode.class);
    }

    private HttpHeaders analystHeaders() {
        return authSupport.bearerHeaders(jwtSecret, 305L, List.of("DATA_ANALYST"), List.of("forecast:read", "forecast:write"));
    }
}
