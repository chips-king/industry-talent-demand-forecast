package io.github.chipsking.talentforecast.data.infrastructure.mq;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class IngestionBatchDispatcher {

    private static final Logger log = LoggerFactory.getLogger(IngestionBatchDispatcher.class);

    private final ObjectProvider<RocketMQTemplate> rocketMqTemplateProvider;
    private final ObjectMapper objectMapper;
    private final boolean rocketMqEnabled;
    private final String ingestionTopic;

    public IngestionBatchDispatcher(
            ObjectProvider<RocketMQTemplate> rocketMqTemplateProvider,
            ObjectMapper objectMapper,
            @Value("${app.rocketmq.enabled:true}") boolean rocketMqEnabled,
            @Value("${app.rocketmq.ingestion-topic:talent-ingestion-batches}") String ingestionTopic) {
        this.rocketMqTemplateProvider = rocketMqTemplateProvider;
        this.objectMapper = objectMapper;
        this.rocketMqEnabled = rocketMqEnabled;
        this.ingestionTopic = ingestionTopic;
    }

    public void dispatch(long batchId, String requestId) {
        if (!rocketMqEnabled) {
            log.debug("RocketMQ disabled in current profile, batchId={} remains QUEUED for explicit/worker execution", batchId);
            return;
        }
        RocketMQTemplate template = rocketMqTemplateProvider.getIfAvailable();
        if (template == null) {
            throw new IllegalStateException("RocketMQTemplate unavailable while app.rocketmq.enabled=true");
        }
        try {
            String msg = objectMapper.writeValueAsString(Map.of(
                    "jobType", "INGESTION_BATCH",
                    "batchId", batchId,
                    "requestId", requestId == null ? "" : requestId
            ));
            template.convertAndSend(ingestionTopic, msg);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to dispatch ingestion batch message batchId=" + batchId, ex);
        }
    }
}
