package io.github.chipsking.talentforecast.curriculum.infrastructure.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 跨服务审计投递器（D-07）：优先走 RocketMQ 审计 Topic，关键操作失败时回退 user-service 内部接口。
 */
@Component
public class CrossServiceAuditPublisher {

    private static final Logger log = LoggerFactory.getLogger(CrossServiceAuditPublisher.class);

    private final ObjectProvider<RocketMQTemplate> rocketMqTemplateProvider;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;
    private final boolean rocketMqEnabled;
    private final String auditTopic;
    private final String userServiceBaseUrl;
    private final String internalToken;

    public CrossServiceAuditPublisher(
            ObjectProvider<RocketMQTemplate> rocketMqTemplateProvider,
            ObjectMapper objectMapper,
            @Value("${app.rocketmq.enabled:true}") boolean rocketMqEnabled,
            @Value("${app.rocketmq.audit-topic:talent-audit-events}") String auditTopic,
            @Value("${app.user-service.base-url:http://127.0.0.1:8081}") String userServiceBaseUrl,
            @Value("${app.security.internal-token}") String internalToken) {
        this.rocketMqTemplateProvider = rocketMqTemplateProvider;
        this.objectMapper = objectMapper;
        this.rocketMqEnabled = rocketMqEnabled;
        this.auditTopic = auditTopic;
        this.userServiceBaseUrl = userServiceBaseUrl;
        this.internalToken = internalToken;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(3000);
        this.restTemplate = new RestTemplate(factory);
    }

    public void publish(Long actorId, String eventType, String targetRef, String resultCode,
                        String detail, boolean fallbackOnFailure) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sourceService", "curriculum-service");
        payload.put("sourceEventId", UUID.randomUUID().toString());
        payload.put("actorId", actorId == null ? null : String.valueOf(actorId));
        payload.put("eventType", eventType);
        payload.put("targetRef", targetRef);
        payload.put("resultCode", resultCode);
        payload.put("occurredAt", OffsetDateTime.now(ZoneOffset.ofHours(8)).toString());
        payload.put("detail", detail);

        if (rocketMqEnabled) {
            RocketMQTemplate template = rocketMqTemplateProvider.getIfAvailable();
            if (template != null) {
                try {
                    template.convertAndSend(auditTopic, objectMapper.writeValueAsString(payload));
                    return;
                } catch (Exception ex) {
                    log.warn("RocketMQ audit publish failed eventType={} targetRef={}", eventType, targetRef, ex);
                    if (!fallbackOnFailure) {
                        return;
                    }
                }
            }
        }
        if (fallbackOnFailure) {
            try {
                HttpHeaders headers = new HttpHeaders();
                headers.setContentType(MediaType.APPLICATION_JSON);
                headers.set("X-Internal-Token", internalToken);
                restTemplate.postForEntity(
                        userServiceBaseUrl + "/internal/v1/audit-events",
                        new HttpEntity<>(payload, headers),
                        Void.class
                );
            } catch (Exception ex) {
                log.debug("HTTP fallback audit publish skipped/failed eventType={} targetRef={}: {}",
                        eventType, targetRef, ex.getMessage());
            }
        }
    }
}
