package io.github.chipsking.talentforecast.data.infrastructure.http;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.Optional;

@Component
public class UserConfigClient {

    private static final Logger log = LoggerFactory.getLogger(UserConfigClient.class);

    private final RestTemplate restTemplate;
    private final String userServiceBaseUrl;
    private final String internalToken;

    public UserConfigClient(@Value("${app.user-service.base-url:http://127.0.0.1:8081}") String userServiceBaseUrl,
                            @Value("${app.security.internal-token}") String internalToken) {
        this.userServiceBaseUrl = userServiceBaseUrl;
        this.internalToken = internalToken;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(3000);
        this.restTemplate = new RestTemplate(factory);
    }

    public Optional<String> fetchConfigValue(String configKey) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.set("X-Internal-Token", internalToken);
            ResponseEntity<JsonNode> resp = restTemplate.exchange(
                    userServiceBaseUrl + "/internal/v1/system-configs/" + configKey,
                    HttpMethod.GET,
                    new HttpEntity<>(headers),
                    JsonNode.class
            );
            if (resp.getStatusCode().is2xxSuccessful() && resp.getBody() != null && resp.getBody().has("configValue")) {
                return Optional.ofNullable(resp.getBody().get("configValue").asText(null));
            }
        } catch (Exception ex) {
            log.debug("Failed to fetch system_config {} from user-service: {}", configKey, ex.getMessage());
        }
        return Optional.empty();
    }
}
