package io.github.chipsking.talentforecast.user.interfaces.web;

import io.github.chipsking.talentforecast.user.application.CriticalOperationService;
import io.github.chipsking.talentforecast.user.domain.AuthPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/critical-operations")
public class CriticalOperationController {

    private final CriticalOperationService criticalOperationService;

    public CriticalOperationController(CriticalOperationService criticalOperationService) {
        this.criticalOperationService = criticalOperationService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('critical_operation:read')")
    public ResponseEntity<PageView<CriticalOperationService.CriticalOperationView>> listOperations(
            @RequestParam(required = false) String stateCode,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(criticalOperationService.listOperations(stateCode, cursor, limit));
    }

    @GetMapping("/{operationId}")
    @PreAuthorize("hasAuthority('critical_operation:read')")
    public ResponseEntity<CriticalOperationService.CriticalOperationView> getOperation(
            @PathVariable long operationId) {
        return ResponseEntity.ok(criticalOperationService.getOperation(operationId));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('critical_operation:initiate')")
    public ResponseEntity<CriticalOperationService.CriticalOperationView> initiate(
            @AuthenticationPrincipal AuthPrincipal actor,
            @Valid @RequestBody InitiateCriticalOperationRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(
                criticalOperationService.initiateGenericOperation(
                        actor, request.operationType(), request.targetType(), request.targetId(), request.payload()
                )
        );
    }

    @PostMapping("/{operationId}/reviews")
    @PreAuthorize("hasAuthority('critical_operation:review')")
    public ResponseEntity<CriticalOperationService.CriticalOperationView> submitReview(
            @AuthenticationPrincipal AuthPrincipal actor,
            @PathVariable long operationId,
            @Valid @RequestBody CriticalReviewRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                criticalOperationService.submitReview(actor, operationId, request.decision(), request.reason())
        );
    }

    public record InitiateCriticalOperationRequest(
            @NotBlank(message = "关键操作类型不能为空") String operationType,
            String targetType,
            String targetId,
            Map<String, Object> payload
    ) {}

    public record CriticalReviewRequest(
            @NotBlank(message = "复核决定不能为空") String decision,
            String reason
    ) {}
}
