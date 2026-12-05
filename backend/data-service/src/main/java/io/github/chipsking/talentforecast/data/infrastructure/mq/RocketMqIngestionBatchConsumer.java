package io.github.chipsking.talentforecast.data.infrastructure.mq;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.application.IngestionBatchWorker;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.rocketmq.enabled", havingValue = "true", matchIfMissing = true)
@RocketMQMessageListener(
        topic = "${app.rocketmq.ingestion-topic:talent-ingestion-batches}",
        consumerGroup = "data-service-ingestion-consumer"
)
public class RocketMqIngestionBatchConsumer implements RocketMQListener<String> {

    private final IngestionBatchWorker worker;
    private final ObjectMapper objectMapper;

    public RocketMqIngestionBatchConsumer(IngestionBatchWorker worker, ObjectMapper objectMapper) {
        this.worker = worker;
        this.objectMapper = objectMapper;
    }

    @Override
    public void onMessage(String message) {
        try {
            JsonNode node = objectMapper.readTree(message);
            long batchId = node.path("batchId").asLong();
            String requestId = node.path("requestId").asText("");
            worker.executeBatch(batchId, requestId);
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid ingestion batch MQ payload", ex);
        }
    }
}
