package io.github.chipsking.talentforecast.data.interfaces.web;

import io.github.chipsking.talentforecast.data.application.IngestionBatchService;
import io.github.chipsking.talentforecast.data.domain.DataAuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;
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
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1")
public class IngestionBatchController {

    private final IngestionBatchService ingestionBatchService;

    public IngestionBatchController(IngestionBatchService ingestionBatchService) {
        this.ingestionBatchService = ingestionBatchService;
    }

    @PostMapping(value = "/ingestion-tasks/{taskId}/batches", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('ingestion:write')")
    public ResponseEntity<JobView> submitMultipartBatch(
            @AuthenticationPrincipal DataAuthPrincipal actor,
            @PathVariable long taskId,
            @RequestPart("file") MultipartFile file,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request) {
        JobView view = ingestionBatchService.submitMultipartBatch(
                actor, taskId, file, idempotencyKey, resolveRequestId(request));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(view);
    }

    @PostMapping(value = "/ingestion-tasks/{taskId}/batches", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAuthority('ingestion:write')")
    public ResponseEntity<JobView> submitJsonBatch(
            @AuthenticationPrincipal DataAuthPrincipal actor,
            @PathVariable long taskId,
            @RequestBody IngestionBatchService.IngestionStartCommand command,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request) {
        JobView view = ingestionBatchService.submitJsonBatch(
                actor, taskId, command, idempotencyKey, resolveRequestId(request));
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(view);
    }

    @GetMapping("/ingestion-batches/{batchId}")
    @PreAuthorize("hasAuthority('ingestion:read')")
    public ResponseEntity<JobView> getBatchStatus(@PathVariable long batchId) {
        return ResponseEntity.ok(ingestionBatchService.getBatchStatus(batchId));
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
