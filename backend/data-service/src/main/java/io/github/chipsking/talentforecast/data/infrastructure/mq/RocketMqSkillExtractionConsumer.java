package io.github.chipsking.talentforecast.data.infrastructure.mq;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.application.SkillExtractionWorker;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.rocketmq.enabled", havingValue = "true", matchIfMissing = true)
@RocketMQMessageListener(
        topic = "${app.rocketmq.skill-extraction-topic:talent-skill-extraction-jobs}",
        consumerGroup = "data-service-skill-extraction-consumer"
)
public class RocketMqSkillExtractionConsumer implements RocketMQListener<String> {

    private final SkillExtractionWorker worker;
    private final ObjectMapper objectMapper;

    public RocketMqSkillExtractionConsumer(SkillExtractionWorker worker, ObjectMapper objectMapper) {
        this.worker = worker;
        this.objectMapper = objectMapper;
    }

    @Override
    public void onMessage(String message) {
        try {
            JsonNode node = objectMapper.readTree(message);
            long jobId = node.path("jobId").asLong();
            String requestId = node.path("requestId").asText("");
            worker.executeJob(jobId, requestId);
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid skill extraction MQ payload", ex);
        }
    }
}
