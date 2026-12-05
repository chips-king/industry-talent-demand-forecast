package io.github.chipsking.talentforecast.curriculum.infrastructure.client;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.chipsking.talentforecast.curriculum.domain.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

/**
 * 跨库核验客户端：向 user-service 查询系统口径，向 data-service 核验报告/预测/技能依据。
 */
@Component
public class ExternalEvidenceClient {

    private static final Logger log = LoggerFactory.getLogger(ExternalEvidenceClient.class);

    private final RestTemplate restTemplate;
    private final String userServiceBaseUrl;
    private final String dataServiceBaseUrl;
    private final String internalToken;

    public ExternalEvidenceClient(
            @Value("${app.user-service.base-url:http://127.0.0.1:8081}") String userServiceBaseUrl,
            @Value("${app.data-service.base-url:http://127.0.0.1:8083}") String dataServiceBaseUrl,
            @Value("${app.security.internal-token}") String internalToken) {
        this.userServiceBaseUrl = userServiceBaseUrl;
        this.dataServiceBaseUrl = dataServiceBaseUrl;
        this.internalToken = internalToken;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(4000);
        this.restTemplate = new RestTemplate(factory);
    }

    public int getProgramAdjustmentAnnualMinItems() {
        try {
            ResponseEntity<JsonNode> resp = exchangeGet(
                    userServiceBaseUrl + "/internal/v1/system-configs/program_adjustment.annual_min_items");
            if (resp.getStatusCode().is2xxSuccessful() && resp.getBody() != null && resp.getBody().has("configValue")) {
                return Math.max(1, Integer.parseInt(resp.getBody().get("configValue").asText("4").trim()));
            }
        } catch (Exception ex) {
            log.debug("Fallback to default program_adjustment.annual_min_items=4: {}", ex.getMessage());
        }
        return 4;
    }

    public ReportEvidence verifyReportExists(long reportId) {
        JsonNode body = fetchOrThrow(
                dataServiceBaseUrl + "/internal/v1/reports/" + reportId,
                "REPORT_NOT_FOUND",
                "引用的分析/年度报告不存在: " + reportId,
                "产业数据服务不可用，无法核验报告依据"
        );
        String stateCode = body.path("stateCode").asText("");
        if (!"SUCCEEDED".equalsIgnoreCase(stateCode)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REPORT_NOT_SUCCEEDED",
                    "引用的报告尚未生成完成，当前状态：" + stateCode);
        }
        return new ReportEvidence(
                body.path("reportId").asText(String.valueOf(reportId)),
                stateCode,
                body.path("title").asText("")
        );
    }

    public ForecastEvidence verifyForecastRunExists(long runId) {
        JsonNode body = fetchOrThrow(
                dataServiceBaseUrl + "/internal/v1/forecast-runs/" + runId,
                "FORECAST_RUN_NOT_FOUND",
                "引用的需求预测任务不存在: " + runId,
                "产业数据服务不可用，无法核验预测依据"
        );
        String status = body.path("status").asText("");
        if (!"SUCCEEDED".equalsIgnoreCase(status)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "FORECAST_NOT_SUCCEEDED",
                    "引用的预测任务尚未完成，当前状态：" + status);
        }
        return new ForecastEvidence(body.path("jobId").asText(String.valueOf(runId)), status);
    }

    public SkillTagEvidence verifySkillTagExists(long skillId) {
        JsonNode body = fetchOrThrow(
                dataServiceBaseUrl + "/internal/v1/skill-tags/" + skillId,
                "SKILL_TAG_NOT_FOUND",
                "引用的岗位技能标签不存在: " + skillId,
                "产业数据服务不可用，无法核验技能标签依据"
        );
        return new SkillTagEvidence(
                body.path("skillId").asText(String.valueOf(skillId)),
                body.path("skillCode").asText(""),
                body.path("skillName").asText("")
        );
    }

    private JsonNode fetchOrThrow(String url, String notFoundCode, String notFoundMsg, String unavailableMsg) {
        try {
            ResponseEntity<JsonNode> resp = exchangeGet(url);
            if (resp.getStatusCode().is2xxSuccessful() && resp.getBody() != null) {
                return resp.getBody();
            }
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE", unavailableMsg);
        } catch (HttpClientErrorException.NotFound ex) {
            throw new ApiException(HttpStatus.NOT_FOUND, notFoundCode, notFoundMsg, ex);
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE", unavailableMsg, ex);
        }
    }

    private ResponseEntity<JsonNode> exchangeGet(String url) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Internal-Token", internalToken);
        return restTemplate.exchange(url, HttpMethod.GET, new HttpEntity<>(headers), JsonNode.class);
    }

    public record ReportEvidence(String reportId, String stateCode, String title) {}

    public record ForecastEvidence(String runId, String status) {}

    public record SkillTagEvidence(String skillId, String skillCode, String skillName) {}
}
