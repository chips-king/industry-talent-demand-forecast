package io.github.chipsking.talentforecast.curriculum;

import com.fasterxml.jackson.databind.JsonNode;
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

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

// Implements: SCN-02, REQ-07, REQ-08, AC-07, AC-08
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class CurriculumAndSubmissionIntegrationTest extends AbstractCurriculumMysqlTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TestAuthSupport authSupport;

    @Value("${app.security.jwt-secret}")
    private String jwtSecret;

    @Test
    void ac07ShouldServeSeededAiCurriculumCourseDetailsRevisionsAndAuthorizedDownloads() {
        HttpHeaders teacherHeaders = authSupport.bearerHeaders(jwtSecret, 3001L,
                List.of("TEACHER"),
                List.of("curriculum:read", "course:read", "course_submission:read", "course_submission:write", "resource:download"));
        teacherHeaders.setContentType(MediaType.APPLICATION_JSON);

        HttpHeaders directorHeaders = authSupport.bearerHeaders(jwtSecret, 3002L,
                List.of("PROGRAM_DIRECTOR"),
                List.of("curriculum:read", "curriculum:write", "course:read", "course_revision:write",
                        "course_submission:read", "course_submission:review", "resource:download"));
        directorHeaders.setContentType(MediaType.APPLICATION_JSON);

        HttpHeaders analystHeaders = authSupport.bearerHeaders(jwtSecret, 3003L,
                List.of("DATA_ANALYST"),
                List.of("dashboard:read", "posting:read", "curriculum:read"));

        // 1. Seeded AI curriculum & 3 courses + knowledge skill points (AC-07)
        ResponseEntity<JsonNode> listResp = restTemplate.exchange(
                "/api/v1/curricula", HttpMethod.GET, new HttpEntity<>(teacherHeaders), JsonNode.class);
        assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResp.getBody().isArray()).isTrue();
        assertThat(listResp.getBody().size()).isGreaterThanOrEqualTo(1);

        JsonNode seededScheme = listResp.getBody().get(0);
        assertThat(seededScheme.path("programCode").asText()).isEqualTo("SE_AI");
        assertThat(seededScheme.path("courses").size()).isGreaterThanOrEqualTo(3);

        String courseId = seededScheme.path("courses").get(0).path("courseId").asText();
        ResponseEntity<JsonNode> courseResp = restTemplate.exchange(
                "/api/v1/courses/" + courseId, HttpMethod.GET, new HttpEntity<>(teacherHeaders), JsonNode.class);
        assertThat(courseResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(courseResp.getBody().path("currentRevision").path("knowledgeSkillPoints").size()).isGreaterThanOrEqualTo(3);

        String seededRevisionId = courseResp.getBody().path("currentRevision").path("revisionId").asText();
        String seededResourceKey = courseResp.getBody().path("currentRevision").path("resources").get(0).path("resourceKey").asText();

        // 2. Teacher can download seeded resource (200); Data Analyst lacks resource:download (403); missing resource (404)
        ResponseEntity<byte[]> teacherDownload = restTemplate.exchange(
                "/api/v1/courses/" + courseId + "/revisions/" + seededRevisionId + "/resources/" + seededResourceKey + "/download",
                HttpMethod.GET, new HttpEntity<>(teacherHeaders), byte[].class);
        assertThat(teacherDownload.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(new String(teacherDownload.getBody(), StandardCharsets.UTF_8)).contains("SE-AI-");

        assertThat(restTemplate.exchange(
                "/api/v1/courses/" + courseId + "/revisions/" + seededRevisionId + "/resources/" + seededResourceKey + "/download",
                HttpMethod.GET, new HttpEntity<>(analystHeaders), JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        assertThat(restTemplate.exchange(
                "/api/v1/courses/" + courseId + "/revisions/" + seededRevisionId + "/resources/missing-key/download",
                HttpMethod.GET, new HttpEntity<>(teacherHeaders), JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

        // 3. Register new curriculum scheme version; duplicate version -> 409
        String programId = seededScheme.path("programId").asText();
        String version = "2027." + UUID.randomUUID().toString().substring(0, 4);
        ResponseEntity<JsonNode> regResp = restTemplate.exchange(
                "/api/v1/curricula", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "programId", programId,
                        "schemeName", "AI 协同软件工程课程体系（迭代测试版）",
                        "schemeVersion", version,
                        "courseIds", List.of(courseId)
                ), directorHeaders),
                JsonNode.class
        );
        assertThat(regResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        assertThat(restTemplate.exchange(
                "/api/v1/curricula", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "programId", programId,
                        "schemeName", "重复版本",
                        "schemeVersion", version,
                        "courseIds", List.of(courseId)
                ), directorHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // 4. TEACHER cannot publish revision -> 403; PROGRAM_DIRECTOR publishes stored file revision -> 201 + download matches exact bytes
        byte[] guideBytes = "# AI Agent 协同开发实验指导\n步骤 1：编写契约测试。".getBytes(StandardCharsets.UTF_8);
        Map<String, Object> revisionBody = Map.of(
                "summary", "结合 2024 长三角技能热度新增 AI Agent 实训单元",
                "syllabus", "新增契约测试与提示词评测章节",
                "expectedCurrentRevisionId", String.valueOf(seededRevisionId),
                "knowledgeSkillPoints", List.of(
                        Map.of("pointName", "Agent 工作流编排", "content", "基于工具调用构建确定性多步工程工作流"),
                        Map.of("pointName", "提示词回归评测", "content", "围绕 JSON Schema 成功率建立离线评测集")
                ),
                "resources", List.of(
                        Map.of(
                                "resourceKey", "lab-guide-v2",
                                "fileName", "AI-Agent-实验指导.md",
                                "contentType", "text/markdown; charset=UTF-8",
                                "base64Content", Base64.getEncoder().encodeToString(guideBytes)
                        )
                )
        );
        assertThat(restTemplate.exchange(
                "/api/v1/courses/" + courseId + "/revisions", HttpMethod.POST,
                new HttpEntity<>(revisionBody, teacherHeaders), JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        ResponseEntity<JsonNode> revResp = restTemplate.exchange(
                "/api/v1/courses/" + courseId + "/revisions", HttpMethod.POST,
                new HttpEntity<>(revisionBody, directorHeaders), JsonNode.class);
        assertThat(revResp.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String newRevId = revResp.getBody().path("revisionId").asText();

        ResponseEntity<byte[]> newDownload = restTemplate.exchange(
                "/api/v1/courses/" + courseId + "/revisions/" + newRevId + "/resources/lab-guide-v2/download",
                HttpMethod.GET, new HttpEntity<>(teacherHeaders), byte[].class);
        assertThat(newDownload.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(newDownload.getBody()).isEqualTo(guideBytes);
    }

    @Test
    void ac08ShouldEnforceSubmissionIdempotencyResubmissionConstraintAndApprovalDecoupling() {
        Long courseId = jdbcTemplate.queryForObject(
                "SELECT id FROM course WHERE course_code = 'SE-AI-201' LIMIT 1", Long.class);
        Long initialRevId = jdbcTemplate.queryForObject(
                "SELECT current_revision_id FROM course WHERE id = ?", Long.class, courseId);
        assertThat(courseId).isNotNull();
        assertThat(initialRevId).isNotNull();

        HttpHeaders teacherHeaders = authSupport.bearerHeaders(jwtSecret, 3101L,
                List.of("TEACHER"),
                List.of("curriculum:read", "course:read", "course_submission:read", "course_submission:write", "resource:download"));
        teacherHeaders.setContentType(MediaType.APPLICATION_JSON);

        HttpHeaders directorHeaders = authSupport.bearerHeaders(jwtSecret, 3102L,
                List.of("PROGRAM_DIRECTOR"),
                List.of("curriculum:read", "course:read", "course_revision:write", "course_submission:read", "course_submission:review"));
        directorHeaders.setContentType(MediaType.APPLICATION_JSON);

        // 1. PROGRAM_DIRECTOR lacks course_submission:write -> 403
        assertThat(restTemplate.exchange(
                "/api/v1/course-update-submissions", HttpMethod.POST,
                new HttpEntity<>(Map.of("courseId", String.valueOf(courseId), "proposalContent", "负责人越权越代教师提交"), directorHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // 2. TEACHER submits with Idempotency-Key -> same key replays same submissionId, different payload -> 409
        String idemKey = "sub-idem-" + UUID.randomUUID();
        HttpHeaders idemHeaders = new HttpHeaders();
        idemHeaders.putAll(teacherHeaders);
        idemHeaders.set("Idempotency-Key", idemKey);

        Map<String, Object> firstProposal = Map.of(
                "courseId", String.valueOf(courseId),
                "proposalContent", "建议补充长三角微服务可观测与灰度发布案例"
        );
        ResponseEntity<JsonNode> sub1 = restTemplate.exchange(
                "/api/v1/course-update-submissions", HttpMethod.POST,
                new HttpEntity<>(firstProposal, idemHeaders), JsonNode.class);
        assertThat(sub1.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String sub1Id = sub1.getBody().path("submissionId").asText();

        ResponseEntity<JsonNode> replay = restTemplate.exchange(
                "/api/v1/course-update-submissions", HttpMethod.POST,
                new HttpEntity<>(firstProposal, idemHeaders), JsonNode.class);
        assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(replay.getBody().path("submissionId").asText()).isEqualTo(sub1Id);

        assertThat(restTemplate.exchange(
                "/api/v1/course-update-submissions", HttpMethod.POST,
                new HttpEntity<>(Map.of("courseId", String.valueOf(courseId), "proposalContent", "换个内容重用幂等键"), idemHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // 3. TEACHER cannot review -> 403; PROGRAM_DIRECTOR rejects -> 200; duplicate review -> 409
        assertThat(restTemplate.exchange(
                "/api/v1/course-update-submissions/" + sub1Id + "/review", HttpMethod.PUT,
                new HttpEntity<>(Map.of("decision", "APPROVED", "reason", "越权审批"), teacherHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        ResponseEntity<JsonNode> rejectResp = restTemplate.exchange(
                "/api/v1/course-update-submissions/" + sub1Id + "/review", HttpMethod.PUT,
                new HttpEntity<>(Map.of("decision", "REJECTED", "reason", "需补充实践学时分配说明"), directorHeaders),
                JsonNode.class
        );
        assertThat(rejectResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(rejectResp.getBody().path("reviewStatus").asText()).isEqualTo("REJECTED");

        assertThat(restTemplate.exchange(
                "/api/v1/course-update-submissions/" + sub1Id + "/review", HttpMethod.PUT,
                new HttpEntity<>(Map.of("decision", "APPROVED", "reason", "重复审批"), directorHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // 4. Resubmit referencing rejected previousSubmissionId -> 201; second resubmission referencing same -> 409 (uk_submission_previous)
        ResponseEntity<JsonNode> resub = restTemplate.exchange(
                "/api/v1/course-update-submissions", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "courseId", String.valueOf(courseId),
                        "previousSubmissionId", sub1Id,
                        "proposalContent", "补充实践学时分配表与微服务灰度发布实验"
                ), teacherHeaders),
                JsonNode.class
        );
        assertThat(resub.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String sub2Id = resub.getBody().path("submissionId").asText();

        assertThat(restTemplate.exchange(
                "/api/v1/course-update-submissions", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "courseId", String.valueOf(courseId),
                        "previousSubmissionId", sub1Id,
                        "proposalContent", "同一退回单重复重提"
                ), teacherHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // 5. PROGRAM_DIRECTOR approves resubmission -> 200, AND course.current_revision_id stays unchanged (decoupled)
        ResponseEntity<JsonNode> approveResp = restTemplate.exchange(
                "/api/v1/course-update-submissions/" + sub2Id + "/review", HttpMethod.PUT,
                new HttpEntity<>(Map.of("decision", "APPROVED", "reason", "重提说明完整，准予后续发布版本"), directorHeaders),
                JsonNode.class
        );
        assertThat(approveResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(approveResp.getBody().path("reviewStatus").asText()).isEqualTo("APPROVED");

        Long revAfterApproval = jdbcTemplate.queryForObject(
                "SELECT current_revision_id FROM course WHERE id = ?", Long.class, courseId);
        assertThat(revAfterApproval).isEqualTo(initialRevId);

        ResponseEntity<JsonNode> querySub = restTemplate.exchange(
                "/api/v1/course-update-submissions/" + sub2Id, HttpMethod.GET,
                new HttpEntity<>(teacherHeaders), JsonNode.class);
        assertThat(querySub.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(querySub.getBody().path("previousSubmissionId").asText()).isEqualTo(sub1Id);
        assertThat(querySub.getBody().path("reviewStatus").asText()).isEqualTo("APPROVED");

        // 6. Self-review forbidden -> 403 even if actor holds both write and review authorities
        HttpHeaders selfDualHeaders = authSupport.bearerHeaders(jwtSecret, 3101L,
                List.of("TEACHER", "PROGRAM_DIRECTOR"),
                List.of("course_submission:write", "course_submission:review"));
        selfDualHeaders.setContentType(MediaType.APPLICATION_JSON);
        assertThat(restTemplate.exchange(
                "/api/v1/course-update-submissions/" + sub2Id + "/review", HttpMethod.PUT,
                new HttpEntity<>(Map.of("decision", "APPROVED", "reason", "自我审批尝试"), selfDualHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // 7. Linking unapproved (REJECTED) submission -> 409 SUBMISSION_NOT_APPROVED; stale or omitted expectedCurrentRevisionId -> 409
        ResponseEntity<JsonNode> rejectedLinkResp = restTemplate.exchange(
                "/api/v1/courses/" + courseId + "/revisions", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "summary", "试图关联被退回单据发布版本",
                        "sourceSubmissionId", sub1Id,
                        "expectedCurrentRevisionId", String.valueOf(initialRevId)
                ), directorHeaders),
                JsonNode.class
        );
        assertThat(rejectedLinkResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(rejectedLinkResp.getBody().path("errorCode").asText()).isEqualTo("SUBMISSION_NOT_APPROVED");

        assertThat(restTemplate.exchange(
                "/api/v1/courses/" + courseId + "/revisions", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "summary", "并发过期版本号尝试",
                        "sourceSubmissionId", sub2Id,
                        "expectedCurrentRevisionId", "9999999"
                ), directorHeaders),
                JsonNode.class
        ).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        ResponseEntity<JsonNode> missingExpectedResp = restTemplate.exchange(
                "/api/v1/courses/" + courseId + "/revisions", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "summary", "试图省略预期版本绕过并发校验",
                        "sourceSubmissionId", sub2Id
                ), directorHeaders),
                JsonNode.class
        );
        assertThat(missingExpectedResp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(missingExpectedResp.getBody().path("errorCode").asText()).isEqualTo("MISSING_EXPECTED_REVISION_ID");

        // 8. Valid authorized revision linking approved submission + exact expectedCurrentRevisionId -> 201
        ResponseEntity<JsonNode> linkedRev = restTemplate.exchange(
                "/api/v1/courses/" + courseId + "/revisions", HttpMethod.POST,
                new HttpEntity<>(Map.of(
                        "summary", "采纳审批通过的灰度发布案例更新课程",
                        "sourceSubmissionId", sub2Id,
                        "expectedCurrentRevisionId", String.valueOf(initialRevId),
                        "knowledgeSkillPoints", List.of(Map.of("pointName", "微服务灰度发布", "content", "基于网关权重配置完成金丝雀发布"))
                ), directorHeaders),
                JsonNode.class
        );
        assertThat(linkedRev.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void ac08ShouldReturn409InsteadOf500OnConcurrentPublishForSameCourse() throws Exception {
        Long courseId = jdbcTemplate.queryForObject(
                "SELECT id FROM course WHERE course_code = 'SE-AI-301' LIMIT 1", Long.class);
        assertThat(courseId).isNotNull();
        Long beforeCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_revision WHERE course_id = ?", Long.class, courseId);
        assertThat(beforeCount).isNotNull();

        String latestRevisionId = null;
        int threads = 4;
        for (int round = 0; round < 3; round++) {
            Long currentRevisionId = jdbcTemplate.queryForObject(
                    "SELECT current_revision_id FROM course WHERE id = ?", Long.class, courseId);
            assertThat(currentRevisionId).isNotNull();

            ExecutorService executor = Executors.newFixedThreadPool(threads);
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch start = new CountDownLatch(1);
            List<Callable<ResponseEntity<JsonNode>>> tasks = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                final int workerIndex = i;
                final int currentRound = round;
                tasks.add(() -> {
                    HttpHeaders headers = authSupport.bearerHeaders(jwtSecret, 3201L + workerIndex,
                            List.of("PROGRAM_DIRECTOR"),
                            List.of("curriculum:read", "course:read", "course_revision:write"));
                    headers.setContentType(MediaType.APPLICATION_JSON);
                    Map<String, Object> body = Map.of(
                            "summary", "并发发布轮次-" + currentRound + "-线程-" + workerIndex,
                            "syllabus", "并发发版一致性测试大纲",
                            "expectedCurrentRevisionId", String.valueOf(currentRevisionId)
                    );
                    ready.countDown();
                    assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                    return restTemplate.exchange(
                            "/api/v1/courses/" + courseId + "/revisions",
                            HttpMethod.POST,
                            new HttpEntity<>(body, headers),
                            JsonNode.class
                    );
                });
            }

            List<ResponseEntity<JsonNode>> responses = new ArrayList<>();
            try {
                List<Future<ResponseEntity<JsonNode>>> futures = new ArrayList<>();
                for (Callable<ResponseEntity<JsonNode>> task : tasks) {
                    futures.add(executor.submit(task));
                }
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                start.countDown();
                for (Future<ResponseEntity<JsonNode>> future : futures) {
                    responses.add(future.get(15, TimeUnit.SECONDS));
                }
            } finally {
                executor.shutdownNow();
            }

            long createdCount = responses.stream()
                    .filter(r -> r.getStatusCode() == HttpStatus.CREATED)
                    .count();
            long conflictCount = responses.stream()
                    .filter(r -> r.getStatusCode() == HttpStatus.CONFLICT)
                    .count();
            assertThat(createdCount)
                    .as("round %s responses=%s", round, responses.stream().map(r -> r.getStatusCode() + ":" + r.getBody()).toList())
                    .isEqualTo(1L);
            assertThat(conflictCount)
                    .as("round %s responses=%s", round, responses.stream().map(r -> r.getStatusCode() + ":" + r.getBody()).toList())
                    .isEqualTo((long) (threads - 1));
            for (ResponseEntity<JsonNode> resp : responses) {
                if (resp.getStatusCode() == HttpStatus.CREATED) {
                    latestRevisionId = resp.getBody().path("revisionId").asText();
                } else {
                    assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(resp.getBody().path("errorCode").asText()).isEqualTo("COURSE_REVISION_CONFLICT");
                }
            }
        }

        Long afterCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_revision WHERE course_id = ?", Long.class, courseId);
        Long finalCurrentRevisionId = jdbcTemplate.queryForObject(
                "SELECT current_revision_id FROM course WHERE id = ?", Long.class, courseId);
        assertThat(afterCount).isEqualTo(beforeCount + 3);
        assertThat(String.valueOf(finalCurrentRevisionId)).isEqualTo(latestRevisionId);
    }
}
