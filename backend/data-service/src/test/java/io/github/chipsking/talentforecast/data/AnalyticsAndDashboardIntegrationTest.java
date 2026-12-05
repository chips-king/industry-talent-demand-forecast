package io.github.chipsking.talentforecast.data;

import com.fasterxml.jackson.databind.JsonNode;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Implements: REQ-03, AC-03
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AnalyticsAndDashboardIntegrationTest extends AbstractDataMysqlTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TestAuthSupport authSupport;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Value("${app.security.jwt-secret}")
    private String jwtSecret;

    @Test
    void ac03AndAc04ShouldKeepPostingsAnalyticsSkillAnalyticsAndDashboardStrictlyConsistent() {
        String entName = "长三角数智公司_" + UUID.randomUUID().toString().substring(0, 6);
        String jobName = "大数据开发工程师_" + UUID.randomUUID().toString().substring(0, 6);
        String skillCode1 = "spark_" + UUID.randomUUID().toString().substring(0, 6);
        String skillCode2 = "flink_" + UUID.randomUUID().toString().substring(0, 6);

        jdbcTemplate.update(
                "INSERT INTO enterprise (enterprise_name, identity_basis, industry_code, state_code) VALUES (?, 'Test', 'IT_SERVICE', 'ACTIVE')",
                entName
        );
        Long entId = jdbcTemplate.queryForObject("SELECT id FROM enterprise WHERE enterprise_name = ?", Long.class, entName);
        jdbcTemplate.update("INSERT INTO standard_job (job_name, classification_code, state_code) VALUES (?, 'IT_DATA', 'ACTIVE')", jobName);
        Long stdJobId = jdbcTemplate.queryForObject("SELECT id FROM standard_job WHERE job_name = ?", Long.class, jobName);

        jdbcTemplate.update("INSERT INTO skill_tag (skill_code, skill_name, kind_code, state_code) VALUES (?, 'Spark', 'DEV_TOOL', 'ACTIVE')",
                skillCode1.getBytes(StandardCharsets.UTF_8));
        Long skillId1 = jdbcTemplate.queryForObject("SELECT id FROM skill_tag WHERE skill_code = ?", Long.class, skillCode1.getBytes(StandardCharsets.UTF_8));
        jdbcTemplate.update("INSERT INTO skill_tag (skill_code, skill_name, kind_code, state_code) VALUES (?, 'Flink', 'DEV_TOOL', 'ACTIVE')",
                skillCode2.getBytes(StandardCharsets.UTF_8));
        Long skillId2 = jdbcTemplate.queryForObject("SELECT id FROM skill_tag WHERE skill_code = ?", Long.class, skillCode2.getBytes(StandardCharsets.UTF_8));

        Long jsProvinceId = jdbcTemplate.queryForObject("SELECT id FROM region WHERE region_code = '320000'", Long.class);
        Long njCityId = jdbcTemplate.queryForObject("SELECT id FROM region WHERE region_code = '320100'", Long.class);
        Long szCityId = jdbcTemplate.queryForObject("SELECT id FROM region WHERE region_code = '320500'", Long.class);
        Long hzCityId = jdbcTemplate.queryForObject("SELECT id FROM region WHERE region_code = '330100'", Long.class);

        // Posting 1 mapped to TWO cities (Nanjing + Suzhou) and TWO skills -> MUST count as 1 posting in Jiangsu / posting-analytics / dashboard!
        long p1 = insertPosting(entId, stdJobId, jobName, 18000, 26000, "BACHELOR", LocalDate.of(2024, 6, 15), "ACTIVE");
        jdbcTemplate.update("INSERT INTO posting_region (posting_id, region_id) VALUES (?, ?), (?, ?)", p1, njCityId, p1, szCityId);
        jdbcTemplate.update(
                "INSERT INTO posting_skill (posting_id, skill_id, evidence, state_code) VALUES (?, ?, 'Spark', 'MANUAL_CONFIRMED'), (?, ?, 'Flink', 'AUTO_EXTRACTED')",
                p1, skillId1, p1, skillId2);

        // Posting 2 in Hangzhou (Zhejiang) with Spark only
        long p2 = insertPosting(entId, stdJobId, jobName, 12000, 18000, "MASTER", LocalDate.of(2024, 7, 20), "ACTIVE");
        jdbcTemplate.update("INSERT INTO posting_region (posting_id, region_id) VALUES (?, ?)", p2, hzCityId);
        jdbcTemplate.update(
                "INSERT INTO posting_skill (posting_id, skill_id, evidence, state_code) VALUES (?, ?, 'Spark', 'MANUAL_CONFIRMED')",
                p2, skillId1);

        // Posting 3 is MERGED -> MUST NOT appear in any count!
        long p3 = insertPosting(entId, stdJobId, jobName, 20000, 30000, "BACHELOR", LocalDate.of(2024, 7, 25), "MERGED");
        jdbcTemplate.update("INSERT INTO posting_region (posting_id, region_id) VALUES (?, ?)", p3, njCityId);

        HttpHeaders analyst = analystHeaders();
        String baseFilter = "?enterpriseId=" + entId + "&dateFrom=2024-06-01&dateTo=2024-08-31";

        ResponseEntity<JsonNode> listResp = restTemplate.exchange(
                "/api/v1/postings" + baseFilter, HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResp.getBody().path("total").asInt()).isEqualTo(2);
        assertThat(listResp.getBody().path("items").size()).isEqualTo(2);

        ResponseEntity<JsonNode> analyticsResp = restTemplate.exchange(
                "/api/v1/posting-analytics" + baseFilter, HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(analyticsResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(analyticsResp.getBody().path("totalPostings").asInt()).isEqualTo(2);
        assertThat(analyticsResp.getBody().path("monthlyTrends").size()).isEqualTo(2);

        ResponseEntity<JsonNode> dashboardResp = restTemplate.exchange(
                "/api/v1/dashboard/overview" + baseFilter, HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(dashboardResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(dashboardResp.getBody().path("totalPostings").asInt()).isEqualTo(2);
        // Jiangsu totalPostings must be 1 (not 2 despite p1 having Nanjing + Suzhou)
        JsonNode regions = dashboardResp.getBody().path("regionDistribution");
        int jsCount = 0;
        for (JsonNode r : regions) {
            if (String.valueOf(jsProvinceId).equals(r.path("regionId").asText())) {
                jsCount = r.path("postingCount").asInt();
            }
        }
        assertThat(jsCount).isEqualTo(1);

        // Redis cache key created cleanly & second filter with provinceId=Jiangsu & cityId=Hangzhou -> 422
        ResponseEntity<JsonNode> mismatchResp = restTemplate.exchange(
                "/api/v1/postings?provinceId=" + jsProvinceId + "&cityId=" + hzCityId,
                HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(mismatchResp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // Out-of-scope regionId -> 422
        ResponseEntity<JsonNode> invalidRegion = restTemplate.exchange(
                "/api/v1/dashboard/overview?provinceId=9999999",
                HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(invalidRegion.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // Skill analytics check (Spark=2, Flink=1, co-occurrence Spark+Flink=1)
        ResponseEntity<JsonNode> skillAnalyticsResp = restTemplate.exchange(
                "/api/v1/skill-analytics" + baseFilter, HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(skillAnalyticsResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(skillAnalyticsResp.getBody().path("totalTaggedPostings").asInt()).isEqualTo(2);
        assertThat(skillAnalyticsResp.getBody().path("topSkills").get(0).path("skillName").asText()).isEqualTo("Spark");
        assertThat(skillAnalyticsResp.getBody().path("topSkills").get(0).path("postingCount").asInt()).isEqualTo(2);
        assertThat(skillAnalyticsResp.getBody().path("coOccurrences").size()).isGreaterThanOrEqualTo(1);

        // Verify dashboard cache invalidates when p2 is merged via posting-merge-reviews
        HttpHeaders mergeHeaders = new HttpHeaders();
        mergeHeaders.putAll(analyst);
        mergeHeaders.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<JsonNode> mergeResp = restTemplate.exchange(
                "/api/v1/posting-merge-reviews",
                HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "candidatePostingId", String.valueOf(p2),
                        "targetPostingId", String.valueOf(p1),
                        "decisionCode", "MERGE",
                        "evidence", Map.of("reason", "cache invalidation check")
                ), mergeHeaders),
                JsonNode.class
        );
        assertThat(mergeResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<JsonNode> afterMergeDashboard = restTemplate.exchange(
                "/api/v1/dashboard/overview" + baseFilter, HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(afterMergeDashboard.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(afterMergeDashboard.getBody().path("totalPostings").asInt()).isEqualTo(1);
    }

    private long insertPosting(long entId, long stdJobId, String jobName, int sMin, int sMax,
                               String eduCode, LocalDate pubDate, String state) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO recruitment_posting (enterprise_id, standard_job_id, original_job_name, salary_text, vacancy_count, published_date, record_state, salary_min, salary_max, education_code, experience_code) " +
                            "VALUES (?, ?, ?, '18-26K', 1, ?, ?, ?, ?, ?, '1_3_YEARS')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, entId);
            ps.setLong(2, stdJobId);
            ps.setString(3, jobName);
            ps.setObject(4, pubDate);
            ps.setString(5, state);
            ps.setInt(6, sMin);
            ps.setInt(7, sMax);
            ps.setString(8, eduCode);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private HttpHeaders analystHeaders() {
        return authSupport.bearerHeaders(
                jwtSecret,
                303L,
                List.of("DATA_ANALYST"),
                List.of("posting:read", "posting:merge", "skill:read", "dashboard:read")
        );
    }
}
