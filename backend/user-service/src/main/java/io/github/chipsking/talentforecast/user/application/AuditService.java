package io.github.chipsking.talentforecast.user.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.user.domain.ApiException;
import io.github.chipsking.talentforecast.user.infrastructure.persistence.AdminAuditMapper;
import io.github.chipsking.talentforecast.user.interfaces.web.PageView;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@Service
public class AuditService {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);

    private final AdminAuditMapper adminAuditMapper;
    private final ObjectMapper objectMapper;

    public AuditService(AdminAuditMapper adminAuditMapper, ObjectMapper objectMapper) {
        this.adminAuditMapper = adminAuditMapper;
        this.objectMapper = objectMapper;
    }

    public PageView<AuditEventView> query(Long actorId,
                                        String eventType,
                                        OffsetDateTime from,
                                        OffsetDateTime to,
                                        String cursorStr,
                                        int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        Long cursor = parseOptionalLong(cursorStr, "cursor");
        String normalizedType = (eventType == null || eventType.isBlank()) ? null : eventType.trim();
        LocalDateTime fromLocal = from == null ? null : from.atZoneSameInstant(CHINA_OFFSET).toLocalDateTime();
        LocalDateTime toLocal = to == null ? null : to.atZoneSameInstant(CHINA_OFFSET).toLocalDateTime();

        List<AdminAuditMapper.AuditEventRow> rows = adminAuditMapper.queryAuditEvents(
                actorId, normalizedType, fromLocal, toLocal, cursor, safeLimit + 1
        );
        boolean hasMore = rows.size() > safeLimit;
        List<AdminAuditMapper.AuditEventRow> pageRows = hasMore ? rows.subList(0, safeLimit) : rows;
        String nextCursor = hasMore ? String.valueOf(pageRows.get(pageRows.size() - 1).id()) : null;

        List<AuditEventView> items = pageRows.stream().map(AuditService::toView).toList();
        long total = adminAuditMapper.countAuditEvents(actorId, normalizedType, fromLocal, toLocal);
        return new PageView<>(items, nextCursor, total);
    }

    public ExportedAudit export(Long actorId,
                                  String eventType,
                                  OffsetDateTime from,
                                  OffsetDateTime to,
                                  String format) {
        String normalizedFormat = format == null ? "csv" : format.trim().toLowerCase();
        if (!"csv".equals(normalizedFormat) && !"json".equals(normalizedFormat)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EXPORT_FORMAT", "导出格式仅支持 csv 或 json");
        }

        String normalizedType = (eventType == null || eventType.isBlank()) ? null : eventType.trim();
        LocalDateTime fromLocal = from == null ? null : from.atZoneSameInstant(CHINA_OFFSET).toLocalDateTime();
        LocalDateTime toLocal = to == null ? null : to.atZoneSameInstant(CHINA_OFFSET).toLocalDateTime();

        List<AuditEventView> events = adminAuditMapper
                .queryAuditEvents(actorId, normalizedType, fromLocal, toLocal, null, 2000)
                .stream()
                .map(AuditService::toView)
                .toList();

        if ("json".equals(normalizedFormat)) {
            try {
                byte[] bytes = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(events);
                return new ExportedAudit(bytes, "application/json;charset=UTF-8", "audit-events.json");
            } catch (Exception ex) {
                throw new IllegalStateException("Failed to serialize audit export JSON", ex);
            }
        }

        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("eventId,actorId,eventType,targetRef,resultCode,occurredAt,sourceService,sourceEventId,detail\n");
        for (AuditEventView ev : events) {
            sb.append(csvCell(ev.eventId())).append(',')
                    .append(csvCell(ev.actorId())).append(',')
                    .append(csvCell(ev.eventType())).append(',')
                    .append(csvCell(ev.targetRef())).append(',')
                    .append(csvCell(ev.resultCode())).append(',')
                    .append(csvCell(ev.occurredAt() != null ? ev.occurredAt().toString() : "")).append(',')
                    .append(csvCell(ev.sourceService())).append(',')
                    .append(csvCell(ev.sourceEventId())).append(',')
                    .append(csvCell(ev.detail())).append('\n');
        }
        return new ExportedAudit(sb.toString().getBytes(StandardCharsets.UTF_8), "text/csv;charset=UTF-8", "audit-events.csv");
    }

    public void ingestCrossServiceEvent(CrossServiceAuditCommand cmd) {
        if (cmd == null
                || isBlank(cmd.sourceService())
                || isBlank(cmd.sourceEventId())
                || isBlank(cmd.eventType())
                || isBlank(cmd.resultCode())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_AUDIT_EVENT", "跨服务审计事件缺少必要字段");
        }
        byte[] sourceEventIdBytes = uuidToBytes(cmd.sourceEventId().trim());
        byte[] sourceServiceBytes = cmd.sourceService().trim().getBytes(StandardCharsets.UTF_8);
        Long actorId = parseOptionalLong(cmd.actorId(), "actorId");
        LocalDateTime occurredAt = cmd.occurredAt() != null
                ? cmd.occurredAt().atZoneSameInstant(CHINA_OFFSET).toLocalDateTime()
                : LocalDateTime.now(CHINA_OFFSET);

        try {
            adminAuditMapper.insertCrossServiceAuditEvent(
                    actorId,
                    cmd.eventType().trim(),
                    cmd.targetRef(),
                    cmd.resultCode().trim(),
                    occurredAt,
                    cmd.detail(),
                    sourceServiceBytes,
                    sourceEventIdBytes
            );
        } catch (DuplicateKeyException ignored) {
            // (source_service, source_event_id) 唯一约束幂等去重
        }
    }

    private static AuditEventView toView(AdminAuditMapper.AuditEventRow row) {
        return new AuditEventView(
                String.valueOf(row.id()),
                row.actorId() == null ? null : String.valueOf(row.actorId()),
                row.eventType(),
                row.targetRef(),
                row.resultCode(),
                OffsetDateTime.of(row.occurredAt(), CHINA_OFFSET),
                row.detail(),
                row.sourceService(),
                bytesToUuidString(row.sourceEventIdBytes())
        );
    }

    private static byte[] uuidToBytes(String uuidStr) {
        try {
            UUID uuid = UUID.fromString(uuidStr);
            return ByteBuffer.allocate(16)
                    .putLong(uuid.getMostSignificantBits())
                    .putLong(uuid.getLeastSignificantBits())
                    .array();
        } catch (IllegalArgumentException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_SOURCE_EVENT_ID", "sourceEventId 必须为合法 UUID");
        }
    }

    private static String bytesToUuidString(byte[] bytes) {
        if (bytes == null || bytes.length != 16) {
            return null;
        }
        ByteBuffer buf = ByteBuffer.wrap(bytes);
        return new UUID(buf.getLong(), buf.getLong()).toString();
    }

    private static Long parseOptionalLong(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", field + " 格式无效");
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String csvCell(String v) {
        if (v == null) {
            return "";
        }
        boolean needsQuotes = v.indexOf(',') >= 0 || v.indexOf('"') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0;
        if (!needsQuotes) {
            return v;
        }
        return '"' + v.replace("\"", "\"\"") + '"';
    }

    public record AuditEventView(
            String eventId,
            String actorId,
            String eventType,
            String targetRef,
            String resultCode,
            OffsetDateTime occurredAt,
            String detail,
            String sourceService,
            String sourceEventId
    ) {
    }

    public record CrossServiceAuditCommand(
            String sourceService,
            String sourceEventId,
            String actorId,
            String eventType,
            String targetRef,
            String resultCode,
            OffsetDateTime occurredAt,
            String detail
    ) {
    }

    public record ExportedAudit(
            byte[] content,
            String contentType,
            String filename
    ) {
    }
}
