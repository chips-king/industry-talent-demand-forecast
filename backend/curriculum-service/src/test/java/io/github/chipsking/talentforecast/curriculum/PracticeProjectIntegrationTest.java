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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

// Implements: SCN-03, REQ-09, AC-09
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class PracticeProjectIntegrationTest extends AbstractCurriculumMysqlTest {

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
    void setupMocks() {
        when(evidenceClient.verifySkillTagExists(501L))
                .thenReturn(new ExternalEvidenceClient.SkillTagEvidence("501", "SPRING_CLOUD", "Spring Cloud"));
        when(evidenceClient.verifySkillTagExists(999L))
                .thenThrow(new ApiException(HttpStatus.NOT_FOUND, "SKILL_TAG_NOT_FOUND", "技能标签不存在: 999"));
        when(evidenceClient.verifyForecastRunExists(701L))
                .thenReturn(new ExternalEvidenceClient.ForecastEvidence("701", "SUCCEEDED"));
        when(evidenceClient.verifyForecastRunExists(702L))
                .thenThrow(new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "FORECAST_NOT_SUCCEEDED", "预测尚未完成"));
    }

    @Test
    void ac09ShouldVerifyEvidenceTrack5EngineeringStagesAndEnforceResourceDownloadAuth() {
        Long seProgramId = jdbcTemplate.queryForObject(
                "SELECT id FROM program WHERE program_code = 'SE_AI' LIMIT 1", Long.class);
        assertThat(seProgramId).isNotNull();

        HttpHeaders directorHeaders = authSupport.bearerHeaders(jwtSecret, 4001L,
                List.of("PROGRAM_DIRECTOR"),
                List.of("practice_project:read", "practice_project:write", "resource:download"));
        directorHeaders.setContentType(MediaType.APPLICATION_JSON);

        HttpHeaders teacherHeaders = authSupport.bearerHeaders(jwtSecret, 4002L,
                List.of("TEACHER"),
                List.of("practice_project:read", "resource:download"));
        teacherHeaders.setContentType(MediaType.APPLICATION_JSON);

        HttpHeaders analystHeaders = authSupport.bearerHeaders(jwtSecret, 4003L,
                List.of("DATA_ANALYST"),
                List.of("dashboard:read", "posting:read", "practice_project:read"));

        // 1. TEACHER cannot create practice project -> 403
        assertThat(restTemplate.exchange(
                "/api/v1/practice-projects", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "programId", String.valueOf(seProgramId),
                        "projectName", "未授权教师创建项目",
                        "caseContent", "说明",
                        "stageCodes", List.of("REQUIREMENTS")
                ), teacherHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // 2. Missing skill tag (404), non-succeeded forecast (422), unknown engineering stage (422)
        assertThat(restTemplate.exchange(
                "/api/v1/practice-projects", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "programId", String.valueOf(seProgramId),
                        "projectName", "缺技能依据项目",
                        "caseContent", "内容",
                        "stageCodes", List.of("REQUIREMENTS"),
                        "referencedSkillIds", List.of("999")
                ), directorHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        assertThat(restTemplate.exchange(
                "/api/v1/practice-projects", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "programId", String.valueOf(seProgramId),
                        "projectName", "未完成预测依据项目",
                        "caseContent", "内容",
                        "stageCodes", List.of("REQUIREMENTS"),
                        "referencedSkillIds", List.of("501"),
                        "referencedForecastRunId", "702"
                ), directorHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        assertThat(restTemplate.exchange(
                "/api/v1/practice-projects", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "programId", String.valueOf(seProgramId),
                        "projectName", "非法环节项目",
                        "caseContent", "内容",
                        "stageCodes", List.of("NONEXISTENT_STAGE")
                ), directorHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // 3. Create project 1 covering first 3 stages (REQUIREMENTS, DESIGN, IMPLEMENTATION) with downloadable attachment
        byte[] specDocBytes = "# 需求与架构实训手册\n覆盖长三角分布式网关设计。".getBytes(StandardCharsets.UTF_8);
        ResponseEntity<JsonNode> proj1Resp = restTemplate.exchange(
                "/api/v1/practice-projects", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "programId", String.valueOf(seProgramId),
                        "projectName", "长三角智能人才分析平台实训（设计开发阶段）",
                        "caseContent", "结合 Spring Cloud 与 RocketMQ 完成高并发采集与需求设计。",
                        "stageCodes", List.of("REQUIREMENTS", "DESIGN", "IMPLEMENTATION"),
                        "referencedSkillIds", List.of("501"),
                        "referencedForecastRunId", "701",
                        "resources", List.of(
                                Map.of(
                                        "resourceName", "系统设计与编码实验手册.md",
                                        "fileName", "design-lab-guide.md",
                                        "contentType", "text/markdown; charset=UTF-8",
                                        "base64Content", Base64.getEncoder().encodeToString(specDocBytes)
                                )
                        )
                ), directorHeaders),
                JsonNode.class
        );
        assertThat(proj1Resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String proj1Id = proj1Resp.getBody().path("projectId").asText();
        String res1Id = proj1Resp.getBody().path("resources").get(0).path("resourceId").asText();

        ResponseEntity<JsonNode> partialList = restTemplate.exchange(
                "/api/v1/practice-projects?programId=" + seProgramId, HttpMethod.GET,
                new HttpEntity<>(teacherHeaders), JsonNode.class);
        assertThat(partialList.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(partialList.getBody().path("stageCoverage").path("coveredStageCount").asInt()).isEqualTo(3);
        assertThat(partialList.getBody().path("stageCoverage").path("requiredStageCount").asInt()).isEqualTo(5);
        assertThat(partialList.getBody().path("stageCoverage").path("allStagesCovered").asBoolean()).isFalse();

        // 4. Create project 2 covering remaining 2 stages (TESTING, DEPLOYMENT_OPS) -> all 5 covered = true
        ResponseEntity<JsonNode> proj2Resp = restTemplate.exchange(
                "/api/v1/practice-projects", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "programId", String.valueOf(seProgramId),
                        "projectName", "智能人才平台测试验证与容器运维实训",
                        "caseContent", "围绕 Testcontainers 与 mysqldump 备份恢复完成上线前验证。",
                        "stageCodes", List.of("TESTING", "DEPLOYMENT_OPS"),
                        "referencedSkillIds", List.of("501"),
                        "referencedForecastRunId", "701",
                        "resources", List.of(
                                Map.of(
                                        "resourceName", "测试运维验收清单.txt",
                                        "fileName", "ops-checklist.txt",
                                        "contentType", "text/plain; charset=UTF-8",
                                        "inlineContent", "CHECK-1: Testcontainers\nCHECK-2: mysqldump"
                                )
                        )
                ), directorHeaders),
                JsonNode.class
        );
        assertThat(proj2Resp.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<JsonNode> fullList = restTemplate.exchange(
                "/api/v1/practice-projects?programId=" + seProgramId, HttpMethod.GET,
                new HttpEntity<>(teacherHeaders), JsonNode.class);
        assertThat(fullList.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(fullList.getBody().path("stageCoverage").path("coveredStageCount").asInt()).isEqualTo(5);
        assertThat(fullList.getBody().path("stageCoverage").path("allStagesCovered").asBoolean()).isTrue();

        // 5. TEACHER downloads resource -> 200 matching bytes; DATA_ANALYST lacks resource:download -> 403; mismatched resource -> 404
        ResponseEntity<byte[]> teacherDownload = restTemplate.exchange(
                "/api/v1/practice-projects/" + proj1Id + "/resources/" + res1Id + "/download",
                HttpMethod.GET, new HttpEntity<>(teacherHeaders), byte[].class);
        assertThat(teacherDownload.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(teacherDownload.getBody()).isEqualTo(specDocBytes);

        assertThat(restTemplate.exchange(
                "/api/v1/practice-projects/" + proj1Id + "/resources/" + res1Id + "/download",
                HttpMethod.GET, new HttpEntity<>(analystHeaders), JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        assertThat(restTemplate.exchange(
                "/api/v1/practice-projects/" + proj1Id + "/resources/999999/download",
                HttpMethod.GET, new HttpEntity<>(teacherHeaders), JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
