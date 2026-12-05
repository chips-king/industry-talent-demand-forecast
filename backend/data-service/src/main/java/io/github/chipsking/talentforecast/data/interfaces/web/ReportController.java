package io.github.chipsking.talentforecast.data.interfaces.web;

import io.github.chipsking.talentforecast.data.application.ReportService;
import io.github.chipsking.talentforecast.data.domain.DataAuthPrincipal;
import io.github.chipsking.talentforecast.data.infrastructure.export.ReportExportRenderer;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportService reportService;

    public ReportController(ReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('report:read')")
    public ResponseEntity<PageView<ReportService.ReportView>> listReports(
            @RequestParam(required = false) String reportKind,
            @RequestParam(required = false) Integer reportYear,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(reportService.listReports(reportKind, reportYear, cursor, limit));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('report:write')")
    public ResponseEntity<ReportService.ReportView> createReport(
            @AuthenticationPrincipal DataAuthPrincipal actor,
            @RequestBody ReportService.CreateReportCommand command,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request) {
        ReportService.ReportCreationResult res = reportService.createReport(
                actor, command, idempotencyKey, resolveRequestId(request));
        HttpStatus status = res.asyncAccepted() ? HttpStatus.ACCEPTED : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(res.view());
    }

    @GetMapping("/{reportId}")
    @PreAuthorize("hasAuthority('report:read')")
    public ResponseEntity<ReportService.ReportView> getReport(@PathVariable long reportId) {
        return ResponseEntity.ok(reportService.getReport(reportId));
    }

    @GetMapping("/{reportId}/export")
    @PreAuthorize("hasAuthority('report:export')")
    public ResponseEntity<byte[]> exportReport(
            @AuthenticationPrincipal DataAuthPrincipal actor,
            @PathVariable long reportId,
            @RequestParam(defaultValue = "docx") String format) {
        ReportExportRenderer.ExportedFile exported = reportService.exportReport(actor, reportId, format);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + exported.filename() + "\"")
                .contentType(MediaType.parseMediaType(exported.contentType()))
                .body(exported.content());
    }

    private static String resolveRequestId(HttpServletRequest request) {
        Object attr = request.getAttribute(RequestIdFilter.HEADER_NAME);
        if (attr != null) {
            return attr.toString();
        }
        String mdc = MDC.get(RequestIdFilter.MDC_KEY);
        return mdc != null ? mdc : "";
    }
}
