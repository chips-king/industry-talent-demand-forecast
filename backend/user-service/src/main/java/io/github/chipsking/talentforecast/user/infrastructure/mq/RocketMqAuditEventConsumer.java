package io.github.chipsking.talentforecast.user.infrastructure.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.user.application.AuditService;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * RocketMQ 跨服务审计消息消费者，按 (source_service, source_event_id) 自动幂等去重。
 */
@Component
@ConditionalOnProperty(name = "app.rocketmq.consumer-enabled", havingValue = "true", matchIfMissing = true)
@RocketMQMessageListener(
        topic = "${app.rocketmq.audit-topic:talent-audit-events}",
        consumerGroup = "user-service-audit-consumer"
)
public class RocketMqAuditEventConsumer implements RocketMQListener<String> {

    private static final Logger log = LoggerFactory.getLogger(RocketMqAuditEventConsumer.class);

    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    public RocketMqAuditEventConsumer(AuditService auditService, ObjectMapper objectMapper) {
        this.auditService = auditService;
        this.objectMapper = objectMapper;
    }

    @Override
    public void onMessage(String message) {
        try {
            AuditService.CrossServiceAuditCommand cmd =
                    objectMapper.readValue(message, AuditService.CrossServiceAuditCommand.class);
            auditService.ingestCrossServiceEvent(cmd);
        } catch (Exception ex) {
            log.error("Failed to consume audit event message={}", message, ex);
            throw new IllegalStateException("Audit message consumption failed", ex);
        }
    }
}
