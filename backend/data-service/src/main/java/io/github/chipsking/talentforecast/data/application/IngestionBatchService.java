package io.github.chipsking.talentforecast.data.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.domain.DataAuthPrincipal;
import io.github.chipsking.talentforecast.data.domain.FileStoragePort;
import io.github.chipsking.talentforecast.data.infrastructure.mq.IngestionBatchDispatcher;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.CatalogMapper;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.IngestionMapper;
import io.github.chipsking.talentforecast.data.infrastructure.redis.RedisIdempotencyService;
import io.github.chipsking.talentforecast.data.interfaces.web.JobView;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

// Implements: REQ-01, AC-01, D-05, D-08
@Service
public class IngestionBatchService {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);

    private final CatalogMapper catalogMapper;
    private final IngestionMapper ingestionMapper;
    private final FileStoragePort fileStoragePort;
    private final RedisIdempotencyService idempotencyService;
    private final IngestionBatchDispatcher dispatcher;
    private final ObjectMapper objectMapper;

    public IngestionBatchService(CatalogMapper catalogMapper,
                                 IngestionMapper ingestionMapper,
                                 FileStoragePort fileStoragePort,
                                 RedisIdempotencyService idempotencyService,
                                 IngestionBatchDispatcher dispatcher,
                                 ObjectMapper objectMapper) {
        this.catalogMapper = catalogMapper;
        this.ingestionMapper = ingestionMapper;
        this.fileStoragePort = fileStoragePort;
        this.idempotencyService = idempotencyService;
        this.dispatcher = dispatcher;
        this.objectMapper = objectMapper;
    }

    public JobView submitMultipartBatch(DataAuthPrincipal actor,
                                        long taskId,
                                        MultipartFile file,
                                        String idempotencyKey,
                                        String requestId) {
        requireActiveTask(taskId);
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_UPLOAD_FILE", "上传文件不能为空");
        }
        String originalName = file.getOriginalFilename() == null ? "upload.xlsx" : file.getOriginalFilename();
        String lower = originalName.toLowerCase();
        if (!lower.endsWith(".xlsx") && !lower.endsWith(".csv")) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "UNSUPPORTED_FILE_TYPE", "仅支持 .xlsx 或 .csv 模板文件");
        }

        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "FILE_READ_FAILED", "读取上传文件失败", ex);
        }

        String digestSource = "FILE|" + taskId + "|" + originalName + "|" + RedisIdempotencyService.sha256Hex(new String(content, StandardCharsets.ISO_8859_1));
        long actorId = actor == null ? 0L : actor.userId();
        return idempotencyService.executeIdempotent("ingestion-batch", actorId, idempotencyKey, digestSource, JobView.class, () -> {
            String relPath = fileStoragePort.store("batches/task-" + taskId, originalName, content);
            return enqueueBatch(taskId, "local://" + relPath, requestId);
        });
    }

    public JobView submitJsonBatch(DataAuthPrincipal actor,
                                   long taskId,
                                   IngestionStartCommand cmd,
                                   String idempotencyKey,
                                   String requestId) {
        requireActiveTask(taskId);
        String mode = cmd == null || cmd.mode() == null ? "" : cmd.mode().trim().toUpperCase();
        if (!"MANUAL_ENTRY".equals(mode) && !"API_CONNECTOR".equals(mode)
                && !"INCREMENTAL".equals(mode) && !"COLLECT".equals(mode)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INGESTION_MODE", "不支持的批次接入模式: " + mode);
        }

        if ("MANUAL_ENTRY".equals(mode)) {
            ManualRecordPayload rec = cmd.record();
            if (rec == null || isBlank(rec.originalJobName()) || isBlank(rec.originRef())) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MISSING_ORIGIN_OR_JOB",
                        "手工补录必须提供岗位名称与可核对原始出处（originRef）");
            }
        } else {
            if (isBlank(cmd.endpointUrl())
                    || !(cmd.endpointUrl().startsWith("http://") || cmd.endpointUrl().startsWith("https://"))) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_ENDPOINT_URL",
                        "接口/采集接入必须提供合法的 http(s) 数据接口地址");
            }
        }

        String serializedCmd;
        try {
            serializedCmd = objectMapper.writeValueAsString(cmd);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize command", ex);
        }

        long actorId = actor == null ? 0L : actor.userId();
        String digestSource = "JSON|" + taskId + "|" + serializedCmd;
        return idempotencyService.executeIdempotent("ingestion-batch", actorId, idempotencyKey, digestSource, JobView.class, () -> {
            if ("MANUAL_ENTRY".equals(mode)) {
                byte[] bytes = serializeManualRecord(cmd.record());
                String relPath = fileStoragePort.store("batches/manual", "manual.json", bytes);
                return enqueueBatch(taskId, "manual://" + relPath, requestId);
            }
            byte[] bytes = serializedCmd.getBytes(StandardCharsets.UTF_8);
            String relPath = fileStoragePort.store("batches/api", "connector.json", bytes);
            return enqueueBatch(taskId, "api://" + relPath, requestId);
        });
    }

    public JobView getBatchStatus(long batchId) {
        IngestionMapper.BatchRow row = ingestionMapper.findBatchById(batchId);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BATCH_NOT_FOUND", "导入批次不存在");
        }
        return toJobView(row);
    }

    public JobView enqueueScheduledBatch(long taskId, String requestId) {
        CatalogMapper.IngestionTaskRow task = catalogMapper.findIngestionTaskById(taskId);
        if (task == null || !"ACTIVE".equals(task.stateCode())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "TASK_NOT_ACTIVE", "定时任务不存在或未启用");
        }
        CatalogMapper.DataSourceRow source = catalogMapper.findDataSourceById(task.sourceId());
        String originRef = source != null ? source.originRef() : "";
        if (originRef.startsWith("http://") || originRef.startsWith("https://")) {
            byte[] descriptor;
            try {
                descriptor = objectMapper.writeValueAsBytes(Map.of("mode", "API_CONNECTOR", "endpointUrl", originRef));
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
            String relPath = fileStoragePort.store("batches/scheduled", "connector.json", descriptor);
            return enqueueBatch(taskId, "api://" + relPath, requestId);
        }
        throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SCHEDULED_ORIGIN_UNSUPPORTED", "定时任务来源非 HTTP 接口");
    }

    private JobView enqueueBatch(long taskId, String inputRef, String requestId) {
        LocalDateTime now = LocalDateTime.now(CHINA_OFFSET);
        String reqId = (requestId == null || requestId.isBlank()) ? "req-batch" : requestId;
        IngestionMapper.NewBatchRow batchRow = new IngestionMapper.NewBatchRow(
                taskId, inputRef, now, reqId.getBytes(StandardCharsets.UTF_8));
        ingestionMapper.insertBatch(batchRow);
        dispatcher.dispatch(batchRow.getId(), reqId);
        return toJobView(ingestionMapper.findBatchById(batchRow.getId()));
    }

    private CatalogMapper.IngestionTaskRow requireActiveTask(long taskId) {
        CatalogMapper.IngestionTaskRow task = catalogMapper.findIngestionTaskById(taskId);
        if (task == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "INGESTION_TASK_NOT_FOUND", "采集任务不存在");
        }
        if (!"ACTIVE".equals(task.stateCode())) {
            throw new ApiException(HttpStatus.CONFLICT, "INGESTION_TASK_DISABLED", "采集任务已停用，禁止受理新批次");
        }
        return task;
    }

    private byte[] serializeManualRecord(ManualRecordPayload rec) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("enterpriseName", rec.enterpriseName());
        map.put("originalJobName", rec.originalJobName());
        map.put("jobDescription", rec.jobDescription());
        map.put("cityName", rec.cityName());
        map.put("publishedDate", rec.publishedDate());
        map.put("industryName", rec.industryName());
        map.put("education", rec.education());
        map.put("experience", rec.experience());
        map.put("salaryMin", rec.salaryMin());
        map.put("salaryMax", rec.salaryMax());
        map.put("salaryText", rec.salaryText());
        map.put("sourceRecordKey", rec.sourceRecordKey());
        map.put("originRef", rec.originRef());
        try {
            return objectMapper.writeValueAsBytes(map);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize manual entry payload", ex);
        }
    }

    private static JobView toJobView(IngestionMapper.BatchRow row) {
        String message = row.failureReason();
        if (message == null || message.isBlank()) {
            message = "SUCCEEDED".equals(row.stateCode()) ? "批次导入完成" : "批次已受理";
        }
        return new JobView(
                String.valueOf(row.id()),
                row.stateCode(),
                new JobView.Progress(row.totalRows(), row.processedRows(), row.failedRows()),
                toOffset(row.acceptedAt()),
                toOffset(row.startedAt()),
                toOffset(row.finishedAt()),
                row.failureCode(),
                message,
                row.requestId()
        );
    }

    private static OffsetDateTime toOffset(LocalDateTime dt) {
        return dt == null ? null : OffsetDateTime.of(dt, CHINA_OFFSET);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    public record IngestionStartCommand(
            String mode,
            String endpointUrl,
            ManualRecordPayload record
    ) {
    }

    public record ManualRecordPayload(
            String enterpriseName,
            String originalJobName,
            String jobDescription,
            String cityName,
            String publishedDate,
            String industryName,
            String education,
            String experience,
            Integer salaryMin,
            Integer salaryMax,
            String salaryText,
            String sourceRecordKey,
            String originRef
    ) {
    }
}
