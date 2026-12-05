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
public class ReportDispatcher {

    private static final Logger log = LoggerFactory.getLogger(ReportDispatcher.class);

    private final ObjectProvider<RocketMQTemplate> rocketMqTemplateProvider;
    private final ObjectMapper objectMapper;
    private final boolean rocketMqEnabled;
    private final String topic;

    public ReportDispatcher(
            ObjectProvider<RocketMQTemplate> rocketMqTemplateProvider,
            ObjectMapper objectMapper,
            @Value("${app.rocketmq.enabled:true}") boolean rocketMqEnabled,
            @Value("${app.rocketmq.report-topic:talent-report-jobs}") String topic) {
        this.rocketMqTemplateProvider = rocketMqTemplateProvider;
        this.objectMapper = objectMapper;
        this.rocketMqEnabled = rocketMqEnabled;
        this.topic = topic;
    }

    public void dispatch(long reportId, String requestId) {
        if (!rocketMqEnabled) {
            log.debug("RocketMQ disabled in current profile, reportId={} remains QUEUED", reportId);
            return;
        }
        RocketMQTemplate template = rocketMqTemplateProvider.getIfAvailable();
        if (template == null) {
            throw new IllegalStateException("RocketMQTemplate unavailable while app.rocketmq.enabled=true");
        }
        try {
            String msg = objectMapper.writeValueAsString(Map.of(
                    "jobType", "REPORT_SUMMARY",
                    "reportId", reportId,
                    "requestId", requestId == null ? "" : requestId
            ));
            template.convertAndSend(topic, msg);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to dispatch report summary job reportId=" + reportId, ex);
        }
    }
}
