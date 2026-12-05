package io.github.chipsking.talentforecast.data.interfaces.web;

import com.fasterxml.jackson.annotation.JsonAlias;
import io.github.chipsking.talentforecast.data.application.QualityGovernanceService;
import io.github.chipsking.talentforecast.data.domain.DataAuthPrincipal;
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
@RequestMapping("/api/v1")
public class QualityGovernanceController {

    private final QualityGovernanceService qualityGovernanceService;

    public QualityGovernanceController(QualityGovernanceService qualityGovernanceService) {
        this.qualityGovernanceService = qualityGovernanceService;
    }

    @GetMapping("/quality-events")
    @PreAuthorize("hasAuthority('quality:read')")
    public ResponseEntity<PageView<QualityGovernanceService.QualityEventView>> listQualityEvents(
            @RequestParam(required = false) Long postingId,
            @RequestParam(required = false) Long sourceRecordId,
            @RequestParam(required = false) String ruleCode,
            @RequestParam(required = false) String eventType,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(qualityGovernanceService.queryQualityEvents(
                postingId, sourceRecordId, ruleCode, eventType, cursor, limit));
    }

    @PostMapping("/quality-events")
    @PreAuthorize("hasAuthority('quality:write')")
    public ResponseEntity<QualityGovernanceService.QualityEventView> createQualityEvent(
            @AuthenticationPrincipal DataAuthPrincipal actor,
            @Valid @RequestBody QualityEventRequest request) {
        QualityGovernanceService.QualityEventView created = qualityGovernanceService.recordOrEvaluateEvent(
                actor,
                request.sourceRecordId(),
                request.postingId(),
                request.precedingEventId(),
                request.ruleCode(),
                request.eventType(),
                request.basis()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/posting-merge-reviews")
    @PreAuthorize("hasAuthority('posting:merge')")
    public ResponseEntity<QualityGovernanceService.PostingMergeReviewView> createMergeReview(
            @AuthenticationPrincipal DataAuthPrincipal actor,
            @Valid @RequestBody PostingMergeReviewRequest request) {
        QualityGovernanceService.PostingMergeReviewView created = qualityGovernanceService.submitMergeReview(
                actor,
                request.candidatePostingId(),
                request.targetPostingId(),
                request.decisionCode(),
                request.evidence()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/postings/{postingId}/sources")
    @PreAuthorize("hasAnyAuthority('posting:read','quality:read')")
    public ResponseEntity<QualityGovernanceService.PostingEvidenceView> getPostingSources(
            @PathVariable long postingId) {
        return ResponseEntity.ok(qualityGovernanceService.getPostingSources(postingId));
    }

    public record QualityEventRequest(
            String sourceRecordId,
            String postingId,
            String precedingEventId,
            String ruleCode,
            @NotBlank(message = "事件类型不能为空") String eventType,
            String basis
    ) {
    }

    public record PostingMergeReviewRequest(
            @NotBlank(message = "候选发布 ID 不能为空") String candidatePostingId,
            @NotBlank(message = "目标发布 ID 不能为空") String targetPostingId,
            @JsonAlias("decision") @NotBlank(message = "归并裁决不能为空") String decisionCode,
            @JsonAlias("evidenceRefs") Map<String, Object> evidence
    ) {
    }
}
