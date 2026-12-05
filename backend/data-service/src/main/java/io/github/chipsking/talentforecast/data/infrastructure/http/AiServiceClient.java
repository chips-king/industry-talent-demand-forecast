package io.github.chipsking.talentforecast.data.infrastructure.http;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class AiServiceClient {

    private final RestTemplate restTemplate;
    private final ObjectMapper objectMapper;
    private final String aiServiceBaseUrl;
    private final String internalToken;

    public AiServiceClient(ObjectMapper objectMapper,
                           @Value("${app.ai-service.base-url:http://127.0.0.1:8082}") String aiServiceBaseUrl,
                           @Value("${app.security.internal-token}") String internalToken) {
        this.objectMapper = objectMapper;
        this.aiServiceBaseUrl = aiServiceBaseUrl;
        this.internalToken = internalToken;

        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(3000);
        rf.setReadTimeout(15000);
        this.restTemplate = new RestTemplate(rf);
    }

    public List<ExtractedSkillItem> extractSkills(String modelConfigVersionId,
                                                  String postingId,
                                                  String originalJobName,
                                                  String jobDescription) {
        JsonNode root = postInternal("/internal/v1/ai/skill-extract", Map.of(
                "modelConfigVersionId", modelConfigVersionId,
                "postingId", postingId,
                "originalJobName", originalJobName,
                "jobDescription", jobDescription
        ));
        List<ExtractedSkillItem> list = new ArrayList<>();
        if (root.has("skills") && root.get("skills").isArray()) {
            for (JsonNode n : root.get("skills")) {
                list.add(new ExtractedSkillItem(
                        n.path("skillName").asText(),
                        n.path("category").asText(),
                        n.path("evidenceField").asText(),
                        n.path("evidence").asText()
                ));
            }
        }
        return list;
    }

    public TagMappingSuggestion mapSkillTag(String modelConfigVersionId,
                                            String rawSkillName,
                                            String category,
                                            String evidence,
                                            List<TagCandidate> candidates) {
        JsonNode root = postInternal("/internal/v1/ai/skill-tag-map", Map.of(
                "modelConfigVersionId", modelConfigVersionId,
                "rawSkillName", rawSkillName,
                "category", category,
                "evidence", evidence,
                "candidates", candidates
        ));
        String suggestedId = root.hasNonNull("suggestedSkillId") ? root.get("suggestedSkillId").asText() : null;
        String reason = root.path("reason").asText("");
        return new TagMappingSuggestion(suggestedId, reason);
    }

    public JsonNode getModelConfigVersion(String modelConfigVersionId) {
        return getInternal("/internal/v1/model-config-versions/" + modelConfigVersionId);
    }

    public JsonNode runForecast(String modelConfigVersionId,
                                List<Map<String, Object>> seriesList,
                                int horizonMonths,
                                int minPeriods,
                                BigDecimal momAlertThreshold) {
        return postInternal("/internal/v1/ai/forecast", Map.of(
                "modelConfigVersionId", modelConfigVersionId,
                "seriesList", seriesList,
                "horizonMonths", horizonMonths,
                "minPeriods", minPeriods,
                "momAlertThreshold", momAlertThreshold
        ));
    }

    public JsonNode evaluateForecastHoldout(String modelConfigVersionId,
                                            List<Map<String, Object>> seriesList,
                                            int minPeriods) {
        return postInternal("/internal/v1/ai/forecast-evaluate", Map.of(
                "modelConfigVersionId", modelConfigVersionId,
                "seriesList", seriesList,
                "minPeriods", minPeriods
        ));
    }

    public JsonNode selectReportSummaryFacts(String modelConfigVersionId, List<Map<String, String>> facts) {
        return postInternal("/internal/v1/ai/report-summary", Map.of(
                "modelConfigVersionId", modelConfigVersionId,
                "facts", facts
        ));
    }

    public JsonNode getInternal(String path) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Internal-Token", internalToken);
        try {
            ResponseEntity<JsonNode> resp = restTemplate.exchange(
                    aiServiceBaseUrl + path,
                    HttpMethod.GET,
                    new HttpEntity<>(headers),
                    JsonNode.class
            );
            return resp.getBody() == null ? objectMapper.createObjectNode() : resp.getBody();
        } catch (HttpStatusCodeException ex) {
            throw translateUpstreamHttpError(ex);
        } catch (ResourceAccessException ex) {
            Throwable cur = ex;
            while (cur != null) {
                if (cur instanceof SocketTimeoutException) {
                    throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "MODEL_TIMEOUT", "AI 服务请求超时", ex);
                }
                cur = cur.getCause();
            }
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_UNAVAILABLE", "AI 服务不可用", ex);
        }
    }

    public JsonNode postInternal(String path, Object body) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Internal-Token", internalToken);
        try {
            ResponseEntity<JsonNode> resp = restTemplate.exchange(
                    aiServiceBaseUrl + path,
                    HttpMethod.POST,
                    new HttpEntity<>(body, headers),
                    JsonNode.class
            );
            return resp.getBody() == null ? objectMapper.createObjectNode() : resp.getBody();
        } catch (HttpStatusCodeException ex) {
            throw translateUpstreamHttpError(ex);
        } catch (ResourceAccessException ex) {
            Throwable cur = ex;
            while (cur != null) {
                if (cur instanceof SocketTimeoutException) {
                    throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "MODEL_TIMEOUT", "模型调用超时", ex);
                }
                cur = cur.getCause();
            }
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_UNAVAILABLE", "AI 服务不可用", ex);
        }
    }

    private ApiException translateUpstreamHttpError(HttpStatusCodeException ex) {
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        if (status == null) {
            status = HttpStatus.SERVICE_UNAVAILABLE;
        }
        try {
            JsonNode err = objectMapper.readTree(ex.getResponseBodyAsString());
            String code = err.path("errorCode").asText("UPSTREAM_ERROR");
            String msg = err.path("message").asText(ex.getMessage());
            return new ApiException(status, code, msg, ex);
        } catch (Exception ignored) {
            return new ApiException(status, "UPSTREAM_ERROR", "AI 服务调用失败", ex);
        }
    }

    public record ExtractedSkillItem(String skillName, String category, String evidenceField, String evidence) {}
    public record TagCandidate(String skillId, String skillName, String category) {}
    public record TagMappingSuggestion(String suggestedSkillId, String reason) {}
}
