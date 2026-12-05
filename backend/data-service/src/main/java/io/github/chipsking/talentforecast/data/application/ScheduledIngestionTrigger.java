package io.github.chipsking.talentforecast.data.application;

import io.github.chipsking.talentforecast.data.infrastructure.persistence.IngestionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 基于 Spring @Scheduled 的定时采集触发器，结合 Redis 短锁防止同周期重复入队。
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class ScheduledIngestionTrigger {

    private static final Logger log = LoggerFactory.getLogger(ScheduledIngestionTrigger.class);
    private static final DateTimeFormatter BUCKET_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmm");

    private final IngestionMapper ingestionMapper;
    private final IngestionBatchService ingestionBatchService;
    private final StringRedisTemplate redisTemplate;

    public ScheduledIngestionTrigger(IngestionMapper ingestionMapper,
                                     IngestionBatchService ingestionBatchService,
                                     StringRedisTemplate redisTemplate) {
        this.ingestionMapper = ingestionMapper;
        this.ingestionBatchService = ingestionBatchService;
        this.redisTemplate = redisTemplate;
    }

    @Scheduled(cron = "${app.scheduling.ingestion-cron:0 */5 * * * *}")
    public void triggerDueTasks() {
        List<Long> taskIds = ingestionMapper.findActiveScheduledTaskIds();
        String bucket = LocalDateTime.now(ZoneOffset.ofHours(8)).format(BUCKET_FMT);
        for (Long taskId : taskIds) {
            String lockKey = "sched:ingestion:" + taskId + ":" + bucket;
            Boolean acquired = redisTemplate.opsForValue().setIfAbsent(lockKey, "1", Duration.ofSeconds(55));
            if (!Boolean.TRUE.equals(acquired)) {
                continue;
            }
            try {
                ingestionBatchService.enqueueScheduledBatch(taskId, "sched-" + taskId + "-" + bucket);
            } catch (Exception ex) {
                log.warn("Scheduled ingestion trigger skipped/failed taskId={} reason={}", taskId, ex.getMessage());
            }
        }
    }
}
