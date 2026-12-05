package io.github.chipsking.talentforecast.curriculum.application;

import io.github.chipsking.talentforecast.curriculum.domain.ApiException;
import io.github.chipsking.talentforecast.curriculum.domain.CurriculumAuthPrincipal;
import io.github.chipsking.talentforecast.curriculum.infrastructure.client.ExternalEvidenceClient;
import io.github.chipsking.talentforecast.curriculum.infrastructure.mq.CrossServiceAuditPublisher;
import io.github.chipsking.talentforecast.curriculum.infrastructure.persistence.ProgramAdjustmentMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Year;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// Implements: SCN-01, REQ-06, AC-06
@Service
public class ProgramAdjustmentService {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);

    private final ProgramAdjustmentMapper mapper;
    private final ExternalEvidenceClient evidenceClient;
    private final CrossServiceAuditPublisher auditPublisher;

    public ProgramAdjustmentService(ProgramAdjustmentMapper mapper,
                                    ExternalEvidenceClient evidenceClient,
                                    CrossServiceAuditPublisher auditPublisher) {
        this.mapper = mapper;
        this.evidenceClient = evidenceClient;
        this.auditPublisher = auditPublisher;
    }

    public ProgramAdjustmentListView listAdjustments(String programIdStr,
                                                     Integer deliveryYear,
                                                     String reviewState,
                                                     String cursorStr,
                                                     int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        Long programId = parseOptionalLong(programIdStr, "programId");
        Long cursor = parseOptionalLong(cursorStr, "cursor");
        String normState = (reviewState == null || reviewState.isBlank())
                ? null
                : reviewState.trim().toUpperCase(Locale.ROOT);

        List<ProgramAdjustmentMapper.AdjustmentRow> rows = mapper.queryAdjustments(
                programId, deliveryYear, normState, cursor, safeLimit + 1);
        boolean hasMore = rows.size() > safeLimit;
        List<ProgramAdjustmentMapper.AdjustmentRow> pageRows = hasMore ? rows.subList(0, safeLimit) : rows;
        String nextCursor = hasMore ? String.valueOf(pageRows.get(pageRows.size() - 1).id()) : null;
        long total = mapper.countAdjustments(programId, deliveryYear, normState);

        List<ProgramAdjustmentView> items = pageRows.stream().map(this::toView).toList();
        int targetYear = deliveryYear != null ? deliveryYear : Year.now(CHINA_OFFSET).getValue();
        int minRequired = evidenceClient.getProgramAdjustmentAnnualMinItems();
        long confirmedAdjustments = mapper.countConfirmedAdjustments(programId, targetYear);
        long confirmedProjects = mapper.countConfirmedLinkedProjects(programId, targetYear);
        long totalConfirmed = confirmedAdjustments + confirmedProjects;

        AnnualSummaryView summary = new AnnualSummaryView(
                targetYear,
                minRequired,
                confirmedAdjustments,
                confirmedProjects,
                totalConfirmed,
                totalConfirmed >= minRequired
        );
        return new ProgramAdjustmentListView(items, nextCursor, total, summary);
    }

    @Transactional
    public ProgramAdjustmentView createAdjustment(CurriculumAuthPrincipal actor,
                                                  String programIdStr,
                                                  String reportIdStr,
                                                  int deliveryYear,
                                                  String suggestion,
                                                  List<String> projectIdStrings) {
        long programId = parseRequiredLong(programIdStr, "programId");
        ProgramAdjustmentMapper.ProgramRow program = mapper.findProgramById(programId);
        if (program == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROGRAM_NOT_FOUND", "指定专业不存在: " + programId);
        }
        if (deliveryYear < 2000 || deliveryYear > 2100) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DELIVERY_YEAR", "交付年度范围无效");
        }
        Long reportId = parseOptionalLong(reportIdStr, "reportId");
        if (reportId != null) {
            evidenceClient.verifyReportExists(reportId);
        }

        Set<Long> projectIds = new LinkedHashSet<>();
        if (projectIdStrings != null) {
            for (String raw : projectIdStrings) {
                if (raw != null && !raw.isBlank()) {
                    long pid = parseRequiredLong(raw, "projectIds");
                    if (mapper.findPracticeProjectId(pid) == null) {
                        throw new ApiException(HttpStatus.NOT_FOUND, "PRACTICE_PROJECT_NOT_FOUND", "配套实践项目不存在: " + pid);
                    }
                    projectIds.add(pid);
                }
            }
        }

        ProgramAdjustmentMapper.NewAdjustmentRow row = new ProgramAdjustmentMapper.NewAdjustmentRow(
                programId, reportId, deliveryYear, suggestion.trim());
        mapper.insertAdjustment(row);
        for (Long pid : projectIds) {
            mapper.insertAdjustmentProject(row.getId(), pid);
        }

        auditPublisher.publish(
                actor.userId(),
                "PROGRAM_ADJUSTMENT_CREATE",
                "program_adjustment:" + row.getId(),
                "SUCCESS",
                "program=" + program.programCode() + ", deliveryYear=" + deliveryYear + ", reportId=" + reportId + ", projectCount=" + projectIds.size(),
                true
        );
        return toView(mapper.findById(row.getId()));
    }

    @Transactional
    public ProgramAdjustmentView reviewAdjustment(CurriculumAuthPrincipal actor,
                                                  long adjustmentId,
                                                  String decisionRaw,
                                                  String comment) {
        String targetState = normalizeReviewState(decisionRaw);
        LocalDateTime now = LocalDateTime.now(CHINA_OFFSET);
        int updated = mapper.markReviewedIfPending(adjustmentId, targetState, actor.userId(), now);
        if (updated == 0) {
            ProgramAdjustmentMapper.AdjustmentRow existing = mapper.findById(adjustmentId);
            if (existing == null) {
                throw new ApiException(HttpStatus.NOT_FOUND, "PROGRAM_ADJUSTMENT_NOT_FOUND", "专业调整建议不存在: " + adjustmentId);
            }
            throw new ApiException(HttpStatus.CONFLICT, "ADJUSTMENT_ALREADY_REVIEWED",
                    "该专业调整建议已完成审阅（当前状态：" + existing.reviewState() + "）");
        }

        auditPublisher.publish(
                actor.userId(),
                "PROGRAM_ADJUSTMENT_REVIEW",
                "program_adjustment:" + adjustmentId,
                targetState,
                "comment=" + (comment == null ? "" : comment.trim()),
                true
        );
        return toView(mapper.findById(adjustmentId));
    }

    private ProgramAdjustmentView toView(ProgramAdjustmentMapper.AdjustmentRow row) {
        List<String> projectIds = mapper.findProjectIdsByAdjustmentId(row.id()).stream()
                .map(String::valueOf)
                .toList();
        return new ProgramAdjustmentView(
                String.valueOf(row.id()),
                String.valueOf(row.programId()),
                row.programCode(),
                row.programName(),
                row.reportId() == null ? null : String.valueOf(row.reportId()),
                row.reviewerId() == null ? null : String.valueOf(row.reviewerId()),
                row.deliveryYear(),
                row.suggestion(),
                row.reviewState(),
                row.reviewedAt() == null ? null : OffsetDateTime.of(row.reviewedAt(), CHINA_OFFSET),
                projectIds
        );
    }

    private static String normalizeReviewState(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REVIEW_DECISION", "审阅决定不能为空");
        }
        String up = raw.trim().toUpperCase(Locale.ROOT);
        if ("CONFIRM".equals(up) || "CONFIRMED".equals(up) || "APPROVE".equals(up) || "APPROVED".equals(up)) {
            return "CONFIRMED";
        }
        if ("REJECT".equals(up) || "REJECTED".equals(up)) {
            return "REJECTED";
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REVIEW_DECISION", "审阅决定必须为 CONFIRMED 或 REJECTED");
    }

    private static long parseRequiredLong(String raw, String field) {
        try {
            return Long.parseLong(raw.trim());
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", field + " 格式无效");
        }
    }

    private static Long parseOptionalLong(String raw, String field) {
        if (raw == null || raw.isBlank()) return null;
        return parseRequiredLong(raw, field);
    }

    public record ProgramAdjustmentView(
            String adjustmentId,
            String programId,
            String programCode,
            String programName,
            String reportId,
            String reviewerId,
            int deliveryYear,
            String suggestion,
            String reviewState,
            OffsetDateTime reviewedAt,
            List<String> projectIds
    ) {}

    public record AnnualSummaryView(
            int deliveryYear,
            int minRequiredItems,
            long confirmedAdjustmentCount,
            long confirmedLinkedProjectCount,
            long totalConfirmedItems,
            boolean meetsAnnualTarget
    ) {}

    public record ProgramAdjustmentListView(
            List<ProgramAdjustmentView> items,
            String nextCursor,
            long total,
            AnnualSummaryView annualSummary
    ) {}
}
