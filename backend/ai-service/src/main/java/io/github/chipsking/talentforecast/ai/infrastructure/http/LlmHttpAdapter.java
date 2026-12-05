package io.github.chipsking.talentforecast.ai.infrastructure.http;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.ai.domain.ApiException;
import io.github.chipsking.talentforecast.ai.domain.ModelConfigRefCodec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;

@Component
public class LlmHttpAdapter {

    private final ObjectMapper objectMapper;
    private final int defaultConnectTimeoutMs;
    private final int defaultReadTimeoutMs;
    private final String defaultBaseUrl;
    private final String defaultApiKey;

    public LlmHttpAdapter(ObjectMapper objectMapper,
                          @Value("${app.llm.connect-timeout-ms:3000}") int defaultConnectTimeoutMs,
                          @Value("${app.llm.read-timeout-ms:10000}") int defaultReadTimeoutMs,
                          @Value("${app.llm.default-base-url:http://127.0.0.1:11434}") String defaultBaseUrl,
                          @Value("${app.llm.api-key:}") String defaultApiKey) {
        this.objectMapper = objectMapper;
        this.defaultConnectTimeoutMs = defaultConnectTimeoutMs;
        this.defaultReadTimeoutMs = defaultReadTimeoutMs;
        this.defaultBaseUrl = defaultBaseUrl;
        this.defaultApiKey = defaultApiKey;
    }

    public String invokeChatCompletion(String modelKey,
                                       String configRef,
                                       String systemPrompt,
                                       String userJsonPayload) {
        return invokeChatCompletion(modelKey, configRef, null, systemPrompt, userJsonPayload);
    }

    public String invokeChatCompletion(String modelKey,
                                       String configRef,
                                       String overrideApiKey,
                                       String systemPrompt,
                                       String userJsonPayload) {
        EndpointSettings settings = resolveEndpoint(modelKey, configRef, overrideApiKey);

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(defaultConnectTimeoutMs);
        factory.setReadTimeout(settings.readTimeoutMs());
        RestTemplate restTemplate = new RestTemplate(factory);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (settings.apiKey() != null && !settings.apiKey().isBlank()) {
            headers.setBearerAuth(settings.apiKey());
        }

        Map<String, Object> body = Map.of(
                "model", settings.modelName(),
                "temperature", 0.0,
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userJsonPayload)
                )
        );

        ResponseEntity<JsonNode> resp;
        try {
            resp = restTemplate.postForEntity(settings.chatCompletionsUrl(), new HttpEntity<>(body, headers), JsonNode.class);
        } catch (ResourceAccessException ex) {
            if (isTimeoutCause(ex)) {
                throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, "MODEL_TIMEOUT", "模型推理请求超时", ex);
            }
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_UNAVAILABLE", "模型服务暂不可用", ex);
        } catch (HttpStatusCodeException ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_UNAVAILABLE",
                    "上游模型服务返回异常状态: " + ex.getStatusCode().value(), ex);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_UNAVAILABLE", "调用模型服务失败", ex);
        }

        JsonNode root = resp.getBody();
        if (root == null || !root.has("choices") || !root.get("choices").isArray() || root.get("choices").isEmpty()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "MODEL_OUTPUT_INVALID", "模型响应缺少 choices 内容");
        }
        JsonNode contentNode = root.get("choices").get(0).path("message").path("content");
        if (!contentNode.isTextual() || contentNode.asText().isBlank()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "MODEL_OUTPUT_INVALID", "模型响应 message.content 为空");
        }
        return contentNode.asText();
    }

    private EndpointSettings resolveEndpoint(String modelKey, String configRef, String overrideApiKey) {
        ModelConfigRefCodec.ParsedConfigRef parsed = ModelConfigRefCodec.parseForInference(objectMapper, configRef);
        if (parsed.isBuiltin()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_MODEL_CONFIG", "内置算法配置不支持 HTTP 推理调用");
        }

        String baseUrl = parsed.endpoint() != null ? parsed.endpoint() : defaultBaseUrl;
        String modelName = parsed.model() != null ? parsed.model() : modelKey;
        int readTimeout = parsed.readTimeoutMs() != null ? parsed.readTimeoutMs() : defaultReadTimeoutMs;

        String apiKey = null;
        if (overrideApiKey != null && !overrideApiKey.isBlank()) {
            apiKey = overrideApiKey.trim();
        } else if (ModelConfigRefCodec.isSameOrigin(baseUrl, defaultBaseUrl)
                && defaultApiKey != null && !defaultApiKey.isBlank()) {
            apiKey = defaultApiKey.trim();
        }

        if (baseUrl == null || !(baseUrl.startsWith("http://") || baseUrl.startsWith("https://"))) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "MODEL_UNAVAILABLE", "未配置可用的模型 HTTP 推理地址");
        }
        String normalized = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        String url = normalized.endsWith("/chat/completions") ? normalized : normalized + "/v1/chat/completions";
        return new EndpointSettings(url, modelName, readTimeout, apiKey);
    }

    private static boolean isTimeoutCause(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SocketTimeoutException) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }

    private record EndpointSettings(String chatCompletionsUrl, String modelName, int readTimeoutMs, String apiKey) {
    }
}
