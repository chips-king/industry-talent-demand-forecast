package io.github.chipsking.talentforecast.curriculum;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.chipsking.talentforecast.curriculum.domain.ApiException;
import io.github.chipsking.talentforecast.curriculum.infrastructure.client.ExternalEvidenceClient;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

// Implements: SCN-01, REQ-06, AC-06
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ProgramAdjustmentIntegrationTest extends AbstractCurriculumMysqlTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TestAuthSupport authSupport;

    @MockitoBean
    private ExternalEvidenceClient evidenceClient;

    @Value("${app.security.jwt-secret}")
    private String jwtSecret;

    @BeforeEach
    void setupEvidenceMocks() {
        when(evidenceClient.getProgramAdjustmentAnnualMinItems()).thenReturn(4);
        when(evidenceClient.verifyReportExists(101L))
                .thenReturn(new ExternalEvidenceClient.ReportEvidence("101", "SUCCEEDED", "2026长三角AI人才需求年度报告"));
        when(evidenceClient.verifyReportExists(999L))
                .thenThrow(new ApiException(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "报告不存在"));
        when(evidenceClient.verifyReportExists(102L))
                .thenThrow(new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REPORT_NOT_SUCCEEDED", "报告未完成"));
    }

    @Test
    void ac06ShouldEnforcePermissionsVerifyEvidenceAndMeetAnnualMinFourItems() {
        Long seProgramId = jdbcTemplate.queryForObject(
                "SELECT id FROM program WHERE program_code = 'SE_AI'", Long.class);
        assertThat(seProgramId).isNotNull();

        long projectA = insertPracticeProject(seProgramId, "长三角智能微服务实训项目");
        long projectB = insertPracticeProject(seProgramId, "大模型工程测试实训项目");

        HttpHeaders directorHeaders = authSupport.bearerHeaders(jwtSecret, 2001L,
                List.of("PROGRAM_DIRECTOR"),
                List.of("program_adjustment:read", "program_adjustment:write", "program_adjustment:review"));
        directorHeaders.setContentType(MediaType.APPLICATION_JSON);

        HttpHeaders teacherHeaders = authSupport.bearerHeaders(jwtSecret, 2002L,
                List.of("TEACHER"),
                List.of("curriculum:read", "course:read", "course_submission:write"));
        teacherHeaders.setContentType(MediaType.APPLICATION_JSON);

        // 1. TEACHER lacks program_adjustment:write / read -> 403
        ResponseEntity<JsonNode> teacherCreate = restTemplate.exchange(
                "/api/v1/program-adjustments", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "programId", String.valueOf(seProgramId),
                        "reportId", "101",
                        "deliveryYear", 2026,
                        "suggestion", "新增 AI 提示词与 RAG 实训方向",
                        "projectIds", List.of(String.valueOf(projectA))
                ), teacherHeaders),
                JsonNode.class
        );
        assertThat(teacherCreate.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // 2. Missing or incomplete data-service report -> 404 / 422
        assertThat(restTemplate.exchange(
                "/api/v1/program-adjustments", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "programId", String.valueOf(seProgramId),
                        "reportId", "999",
                        "deliveryYear", 2026,
                        "suggestion", "引用不存在报告"
                ), directorHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        assertThat(restTemplate.exchange(
                "/api/v1/program-adjustments", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "programId", String.valueOf(seProgramId),
                        "reportId", "102",
                        "deliveryYear", 2026,
                        "suggestion", "引用未完成报告"
                ), directorHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // 3. Create & confirm first adjustment with 1 linked project -> totalConfirmedItems = 2 (< 4)
        ResponseEntity<JsonNode> createFirst = restTemplate.exchange(
                "/api/v1/program-adjustments", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "programId", String.valueOf(seProgramId),
                        "reportId", "101",
                        "deliveryYear", 2026,
                        "suggestion", "2026 增设智能微服务工程课程群并配套项目 A",
                        "projectIds", List.of(String.valueOf(projectA))
                ), directorHeaders),
                JsonNode.class
        );
        assertThat(createFirst.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String adj1Id = createFirst.getBody().path("adjustmentId").asText();
        assertThat(createFirst.getBody().path("reviewState").asText()).isEqualTo("PENDING");

        ResponseEntity<JsonNode> reviewFirst = restTemplate.exchange(
                "/api/v1/program-adjustments/" + adj1Id + "/review", HttpMethod.PUT,
                new HttpEntity<>(Map.of("decision", "CONFIRMED", "comment", "依据充分，同意立项"), directorHeaders),
                JsonNode.class
        );
        assertThat(reviewFirst.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(reviewFirst.getBody().path("reviewState").asText()).isEqualTo("CONFIRMED");

        // Repeat review -> 409
        assertThat(restTemplate.exchange(
                "/api/v1/program-adjustments/" + adj1Id + "/review", HttpMethod.PUT,
                new HttpEntity<>(Map.of("decision", "REJECTED", "comment", "重复审批"), directorHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        ResponseEntity<JsonNode> midQuery = restTemplate.exchange(
                "/api/v1/program-adjustments?deliveryYear=2026", HttpMethod.GET,
                new HttpEntity<>(directorHeaders),
                JsonNode.class
        );
        assertThat(midQuery.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(midQuery.getBody().path("annualSummary").path("minRequiredItems").asInt()).isEqualTo(4);
        assertThat(midQuery.getBody().path("annualSummary").path("totalConfirmedItems").asInt()).isEqualTo(2);
        assertThat(midQuery.getBody().path("annualSummary").path("meetsAnnualTarget").asBoolean()).isFalse();

        // 4. Create & confirm second adjustment with 1 linked project -> totalConfirmedItems = 4 (>= 4, target met)
        ResponseEntity<JsonNode> createSecond = restTemplate.exchange(
                "/api/v1/program-adjustments", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "programId", String.valueOf(seProgramId),
                        "reportId", "101",
                        "deliveryYear", 2026,
                        "suggestion", "2026 强化 AI 测试与智能运维方向实训",
                        "projectIds", List.of(String.valueOf(projectB))
                ), directorHeaders),
                JsonNode.class
        );
        assertThat(createSecond.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String adj2Id = createSecond.getBody().path("adjustmentId").asText();

        assertThat(restTemplate.exchange(
                "/api/v1/program-adjustments/" + adj2Id + "/review", HttpMethod.PUT,
                new HttpEntity<>(Map.of("decision", "CONFIRMED", "comment", "确认配套项目 B"), directorHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<JsonNode> finalQuery = restTemplate.exchange(
                "/api/v1/program-adjustments?deliveryYear=2026", HttpMethod.GET,
                new HttpEntity<>(directorHeaders),
                JsonNode.class
        );
        assertThat(finalQuery.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(finalQuery.getBody().path("annualSummary").path("confirmedAdjustmentCount").asInt()).isEqualTo(2);
        assertThat(finalQuery.getBody().path("annualSummary").path("confirmedLinkedProjectCount").asInt()).isEqualTo(2);
        assertThat(finalQuery.getBody().path("annualSummary").path("totalConfirmedItems").asInt()).isEqualTo(4);
        assertThat(finalQuery.getBody().path("annualSummary").path("meetsAnnualTarget").asBoolean()).isTrue();
    }

    private long insertPracticeProject(long programId, String name) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(conn -> {
            PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO practice_project (program_id, project_name, case_content, state_code) VALUES (?, ?, ?, 'ACTIVE')",
                    Statement.RETURN_GENERATED_KEYS
            );
            ps.setLong(1, programId);
            ps.setString(2, name);
            ps.setString(3, "{\"summary\":\"配套实践项目\"}");
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }
}
