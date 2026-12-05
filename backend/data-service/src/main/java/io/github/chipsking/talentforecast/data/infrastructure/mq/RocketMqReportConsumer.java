package io.github.chipsking.talentforecast.data.infrastructure.mq;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.application.ReportWorker;
import org.apache.rocketmq.spring.annotation.RocketMQMessageListener;
import org.apache.rocketmq.spring.core.RocketMQListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.rocketmq.enabled", havingValue = "true", matchIfMissing = true)
@RocketMQMessageListener(
        topic = "${app.rocketmq.report-topic:talent-report-jobs}",
        consumerGroup = "data-service-report-consumer"
)
public class RocketMqReportConsumer implements RocketMQListener<String> {

    private final ReportWorker worker;
    private final ObjectMapper objectMapper;

    public RocketMqReportConsumer(ReportWorker worker, ObjectMapper objectMapper) {
        this.worker = worker;
        this.objectMapper = objectMapper;
    }

    @Override
    public void onMessage(String message) {
        try {
            JsonNode node = objectMapper.readTree(message);
            long reportId = node.path("reportId").asLong();
            String requestId = node.path("requestId").asText("");
            worker.executeReport(reportId, requestId);
        } catch (RuntimeException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid report summary MQ payload", ex);
        }
    }
}
