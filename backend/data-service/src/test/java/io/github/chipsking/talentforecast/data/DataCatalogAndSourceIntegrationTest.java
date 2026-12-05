package io.github.chipsking.talentforecast.data;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.domain.FileStoragePort;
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
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class DataCatalogAndSourceIntegrationTest extends AbstractDataMysqlTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TestAuthSupport authSupport;

    @Autowired(required = false)
    private FileStoragePort fileStoragePort;

    @Value("${app.security.jwt-secret}")
    private String jwtSecret;

    @Test
    void ac01ShouldQueryAndValidateYangtzeRiverDeltaRegionHierarchy() {
        HttpHeaders analyst = analystHeaders();

        ResponseEntity<JsonNode> listResp = restTemplate.exchange(
                "/api/v1/regions", HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(listResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listResp.getBody().isArray()).isTrue();
        assertThat(listResp.getBody().size()).isGreaterThanOrEqualTo(45);

        // City without valid YRD parent province -> 422
        ResponseEntity<JsonNode> invalidCity = exchangeJson(
                "/api/v1/regions",
                HttpMethod.POST,
                analyst,
                Map.of(
                        "parentId", "99999999",
                        "regionCode", "329900",
                        "regionName", "测试区",
                        "regionLevel", "CITY"
                )
        );
        assertThat(invalidCity.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        // Duplicate regionCode -> 409
        ResponseEntity<JsonNode> dupRegion = exchangeJson(
                "/api/v1/regions",
                HttpMethod.POST,
                analyst,
                Map.of(
                        "regionCode", "320100",
                        "regionName", "南京市",
                        "regionLevel", "CITY",
                        "parentCode", "320000"
                )
        );
        assertThat(dupRegion.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void ac01ShouldEnforceComplianceBasisOnDataSourceAndIngestionTaskCrud() {
        HttpHeaders analyst = analystHeaders();
        HttpHeaders teacher = authSupport.bearerHeaders(
                jwtSecret, 902L, List.of("TEACHER"), List.of("posting:read", "course:read"));

        // Teacher cannot create data source -> 403
        ResponseEntity<JsonNode> forbiddenSource = exchangeJson("/api/v1/data-sources", HttpMethod.POST, teacher, Map.of(
                "sourceKey", "forbidden_src",
                "sourceName", "Test",
                "channel", "TEMPLATE",
                "originRef", "sample.xlsx",
                "complianceBasis", "Authorized"
        ));
        assertThat(forbiddenSource.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

        // Missing complianceBasis -> 400
        ResponseEntity<JsonNode> missingBasis = exchangeJson("/api/v1/data-sources", HttpMethod.POST, analyst, Map.of(
                "sourceKey", "bad_src_" + UUID.randomUUID().toString().substring(0, 6),
                "sourceName", "Missing Basis",
                "channel", "TEMPLATE",
                "originRef", "sample.xlsx"
        ));
        assertThat(missingBasis.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        // Valid data source -> 201, duplicate sourceKey -> 409
        String srcKey = "src_" + UUID.randomUUID().toString().substring(0, 8);
        ResponseEntity<JsonNode> createdSrc = exchangeJson("/api/v1/data-sources", HttpMethod.POST, analyst, Map.of(
                "sourceKey", srcKey,
                "sourceName", "智联招聘2024数据集",
                "channel", "TEMPLATE",
                "originRef", "docs/samples/zhaopin-2024.xlsx",
                "complianceBasis", "校方科研授权使用样本"
        ));
        assertThat(createdSrc.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String sourceId = createdSrc.getBody().path("sourceId").asText();

        ResponseEntity<JsonNode> dupSrc = exchangeJson("/api/v1/data-sources", HttpMethod.POST, analyst, Map.of(
                "sourceKey", srcKey,
                "sourceName", "Dup",
                "channel", "TEMPLATE",
                "originRef", "dup.xlsx",
                "complianceBasis", "Authorized"
        ));
        assertThat(dupSrc.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);

        // IngestionTask GET / POST / PUT
        ResponseEntity<JsonNode> createdTask = exchangeJson("/api/v1/ingestion-tasks", HttpMethod.POST, analyst, Map.of(
                "sourceId", sourceId,
                "methodCode", "TEMPLATE_IMPORT",
                "scheduleRef", "0 0 2 * * ?",
                "stateCode", "ACTIVE"
        ));
        assertThat(createdTask.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String taskId = createdTask.getBody().path("taskId").asText();

        ResponseEntity<JsonNode> updatedTask = exchangeJson("/api/v1/ingestion-tasks/" + taskId, HttpMethod.PUT, analyst, Map.of(
                "sourceId", sourceId,
                "methodCode", "SCHEDULED",
                "scheduleRef", "0 30 3 * * ?",
                "stateCode", "DISABLED"
        ));
        assertThat(updatedTask.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(updatedTask.getBody().path("stateCode").asText()).isEqualTo("DISABLED");

        ResponseEntity<JsonNode> listTasks = restTemplate.exchange(
                "/api/v1/ingestion-tasks", HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(listTasks.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(listTasks.getBody().toString()).contains(taskId);
    }

    @Test
    void ac01ShouldQueryEnterprisesAndStandardJobsAndStoreFilesLocally() throws Exception {
        HttpHeaders analyst = analystHeaders();

        // Partial identityType without identityValue -> 422
        ResponseEntity<JsonNode> partialId = exchangeJson("/api/v1/enterprises", HttpMethod.POST, analyst, Map.of(
                "enterpriseName", "示例软件公司",
                "identityType", "USCC",
                "identityBasis", "公开企业信息",
                "industryCode", "IT_SERVICE"
        ));
        assertThat(partialId.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);

        String entCode = "91320100MA" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        ResponseEntity<JsonNode> createEnt = exchangeJson("/api/v1/enterprises", HttpMethod.POST, analyst, Map.of(
                "enterpriseName", "南京智云软件有限公司",
                "identityType", "USCC",
                "identityValue", entCode,
                "identityBasis", "统一社会信用代码核验",
                "industryCode", "IT_SERVICE"
        ));
        assertThat(createEnt.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<JsonNode> entPage = restTemplate.exchange(
                "/api/v1/enterprises", HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(entPage.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(entPage.getBody().path("items").toString()).contains("南京智云软件有限公司");

        ResponseEntity<JsonNode> createJob = exchangeJson("/api/v1/standard-jobs", HttpMethod.POST, analyst, Map.of(
                "jobName", "Java后端开发工程师",
                "classificationCode", "BACKEND_DEV"
        ));
        assertThat(createJob.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<JsonNode> jobPage = restTemplate.exchange(
                "/api/v1/standard-jobs", HttpMethod.GET, new HttpEntity<>(analyst), JsonNode.class);
        assertThat(jobPage.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(jobPage.getBody().path("items").toString()).contains("Java后端开发工程师");

        // FileStoragePort read/write + traversal prevention
        assertThat(fileStoragePort).isNotNull();
        String relPath = fileStoragePort.store("batches/test", "sample.txt", "hello-yrd".getBytes(StandardCharsets.UTF_8));
        assertThat(fileStoragePort.readBytes(relPath)).isEqualTo("hello-yrd".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> fileStoragePort.readBytes("../../etc/passwd"))
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> assertThat(((ApiException) ex).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    private HttpHeaders analystHeaders() {
        return authSupport.bearerHeaders(
                jwtSecret,
                901L,
                List.of("DATA_ANALYST"),
                List.of("data_source:read", "data_source:write", "ingestion:read", "ingestion:write", "posting:read")
        );
    }

    private ResponseEntity<JsonNode> exchangeJson(String url, HttpMethod method, HttpHeaders headers, Map<String, Object> body) {
        HttpHeaders copy = new HttpHeaders();
        copy.putAll(headers);
        copy.setContentType(MediaType.APPLICATION_JSON);
        return restTemplate.exchange(url, method, new HttpEntity<>(body, copy), JsonNode.class);
    }
}
