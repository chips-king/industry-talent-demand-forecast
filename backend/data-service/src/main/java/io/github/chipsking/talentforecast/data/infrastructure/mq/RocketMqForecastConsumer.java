package io.github.chipsking.talentforecast.data.infrastructure.mq;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.application.ForecastWorker;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.rocketmq.enabled", havingValue = "true", matchIfMissing = true)
@RocketMQMessageListener(
        topic = "${app.rocketmq.forecast-topic:talent-forecast-runs}",
        consumerGroup = "data-service-forecast-consumer"
)
public class RocketMqForecastConsumer implements RocketMQListener<String> {

    private final ForecastWorker worker;
    private final ObjectMapper objectMapper;

    public RocketMqForecastConsumer(ForecastWorker worker, ObjectMapper objectMapper) {
        this.worker = worker;
        this.objectMapper = objectMapper;
    }

    @Override
    public void onMessage(String message) {
        try {
            JsonNode node = objectMapper.readTree(message);
            long runId = node.path("runId").asLong();
            String requestId = node.path("requestId").asText("");
            worker.executeRun(runId, requestId);
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid forecast MQ payload", ex);
        }
    }
}
