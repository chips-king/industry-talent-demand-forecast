package io.github.chipsking.talentforecast.curriculum.interfaces.web;

import io.github.chipsking.talentforecast.curriculum.application.ProgramAdjustmentService;
import io.github.chipsking.talentforecast.curriculum.domain.CurriculumAuthPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/program-adjustments")
public class ProgramAdjustmentController {

    private final ProgramAdjustmentService service;

    public ProgramAdjustmentController(ProgramAdjustmentService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('program_adjustment:read')")
    public ResponseEntity<ProgramAdjustmentService.ProgramAdjustmentListView> list(
            @RequestParam(required = false) String programId,
            @RequestParam(required = false) Integer deliveryYear,
            @RequestParam(required = false) String reviewState,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(service.listAdjustments(programId, deliveryYear, reviewState, cursor, limit));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('program_adjustment:write')")
    public ResponseEntity<ProgramAdjustmentService.ProgramAdjustmentView> create(
            @AuthenticationPrincipal CurriculumAuthPrincipal actor,
            @Valid @RequestBody ProgramAdjustmentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                service.createAdjustment(
                        actor,
                        request.programId(),
                        request.reportId(),
                        request.deliveryYear(),
                        request.suggestion(),
                        request.projectIds()
                )
        );
    }

    @PutMapping("/{adjustmentId}/review")
    @PreAuthorize("hasAuthority('program_adjustment:review')")
    public ResponseEntity<ProgramAdjustmentService.ProgramAdjustmentView> review(
            @AuthenticationPrincipal CurriculumAuthPrincipal actor,
            @PathVariable long adjustmentId,
            @Valid @RequestBody ProgramAdjustmentReviewRequest request) {
        return ResponseEntity.ok(service.reviewAdjustment(actor, adjustmentId, request.decision(), request.comment()));
    }

    public record ProgramAdjustmentRequest(
            @NotBlank(message = "专业标识不能为空") String programId,
            String reportId,
            @NotNull(message = "交付年度不能为空") Integer deliveryYear,
            @NotBlank(message = "调整建议内容不能为空") String suggestion,
            List<String> projectIds
    ) {}

    public record ProgramAdjustmentReviewRequest(
            @NotBlank(message = "审阅决定不能为空") String decision,
            String comment
    ) {}
}
