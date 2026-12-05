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
public class SkillExtractionDispatcher {

    private static final Logger log = LoggerFactory.getLogger(SkillExtractionDispatcher.class);

    private final ObjectProvider<RocketMQTemplate> rocketMqTemplateProvider;
    private final ObjectMapper objectMapper;
    private final boolean rocketMqEnabled;
    private final String topic;

    public SkillExtractionDispatcher(
            ObjectProvider<RocketMQTemplate> rocketMqTemplateProvider,
            ObjectMapper objectMapper,
            @Value("${app.rocketmq.enabled:true}") boolean rocketMqEnabled,
            @Value("${app.rocketmq.skill-extraction-topic:talent-skill-extraction-jobs}") String topic) {
        this.rocketMqTemplateProvider = rocketMqTemplateProvider;
        this.objectMapper = objectMapper;
        this.rocketMqEnabled = rocketMqEnabled;
        this.topic = topic;
    }

    public void dispatch(long jobId, String requestId) {
        if (!rocketMqEnabled) {
            log.debug("RocketMQ disabled in current profile, skill extraction jobId={} remains QUEUED", jobId);
            return;
        }
        RocketMQTemplate template = rocketMqTemplateProvider.getIfAvailable();
        if (template == null) {
            throw new IllegalStateException("RocketMQTemplate unavailable while app.rocketmq.enabled=true");
        }
        try {
            String msg = objectMapper.writeValueAsString(Map.of(
                    "jobType", "SKILL_EXTRACTION",
                    "jobId", jobId,
                    "requestId", requestId == null ? "" : requestId
            ));
            template.convertAndSend(topic, msg);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to dispatch skill extraction jobId=" + jobId, ex);
        }
    }
}
