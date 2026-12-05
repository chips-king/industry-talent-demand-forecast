package io.github.chipsking.talentforecast.data.interfaces.web;

import java.time.OffsetDateTime;

/**
 * 异步任务（采集批次、批量技能抽取、预测任务）统一视图。
 */
public record JobView(
        String jobId,
        String status,
        Progress progress,
        OffsetDateTime acceptedAt,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt,
        String failureCode,
        String message,
        String requestId
) {
    public record Progress(
            int totalCount,
            int processedCount,
            int failedCount
    ) {
    }
}
