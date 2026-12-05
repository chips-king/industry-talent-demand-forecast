package io.github.chipsking.talentforecast.data.interfaces.web;

import io.github.chipsking.talentforecast.data.application.SkillExtractionService;
import io.github.chipsking.talentforecast.data.domain.DataAuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class SkillController {

    private final SkillExtractionService skillExtractionService;

    public SkillController(SkillExtractionService skillExtractionService) {
        this.skillExtractionService = skillExtractionService;
    }

    @GetMapping("/skill-tags")
    @PreAuthorize("hasAuthority('skill:read')")
    public ResponseEntity<List<SkillExtractionService.SkillTagView>> listSkillTags(
            @RequestParam(required = false) String kindCode,
            @RequestParam(required = false) String stateCode) {
        return ResponseEntity.ok(skillExtractionService.listSkillTags(kindCode, stateCode));
    }

    @PostMapping("/skill-tags")
    @PreAuthorize("hasAuthority('skill:write')")
    public ResponseEntity<SkillExtractionService.SkillTagView> createSkillTag(
            @Valid @RequestBody SkillTagRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                skillExtractionService.createSkillTag(request.skillCode(), request.skillName(), request.kindCode())
        );
    }

    @PutMapping("/skill-tags/{skillId}")
    @PreAuthorize("hasAuthority('skill:write')")
    public ResponseEntity<SkillExtractionService.SkillTagView> updateSkillTag(
            @PathVariable long skillId,
            @RequestBody SkillTagUpdateRequest request) {
        return ResponseEntity.ok(
                skillExtractionService.updateSkillTag(skillId, request.skillName(), request.kindCode(), request.stateCode())
        );
    }

    @PostMapping("/postings/{postingId}/skill-extractions")
    @PreAuthorize("hasAuthority('skill:write')")
    public ResponseEntity<SkillExtractionService.PostingSkillsView> extractPostingSkills(
            @AuthenticationPrincipal DataAuthPrincipal actor,
            @PathVariable long postingId,
            @RequestBody(required = false) SkillExtractionRequest request) {
        SkillExtractionService.PostingSkillsView result = skillExtractionService.extractForPosting(
                actor,
                postingId,
                request == null ? null : request.modelConfigVersionId(),
                request == null ? null : request.mappingModelConfigVersionId(),
                request == null ? null : request.useModel()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @PostMapping("/skill-extraction-jobs")
    @PreAuthorize("hasAuthority('skill:write')")
    public ResponseEntity<JobView> submitExtractionJob(
            @AuthenticationPrincipal DataAuthPrincipal actor,
            @RequestBody SkillExtractionService.BatchSkillExtractionCommand command,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(
                skillExtractionService.submitBatchJob(actor, command, idempotencyKey, resolveRequestId(request))
        );
    }

    @GetMapping("/skill-extraction-jobs/{jobId}")
    @PreAuthorize("hasAuthority('skill:read')")
    public ResponseEntity<JobView> getExtractionJob(@PathVariable long jobId) {
        return ResponseEntity.ok(skillExtractionService.getBatchJobStatus(jobId));
    }

    @PutMapping("/postings/{postingId}/skills/{skillId}")
    @PreAuthorize("hasAuthority('skill:write')")
    public ResponseEntity<SkillExtractionService.PostingSkillsView> correctPostingSkill(
            @AuthenticationPrincipal DataAuthPrincipal actor,
            @PathVariable long postingId,
            @PathVariable long skillId,
            @Valid @RequestBody SkillCorrectionRequest request) {
        return ResponseEntity.ok(skillExtractionService.correctPostingSkill(
                actor, postingId, skillId, request.desiredState(), request.evidence(), request.expectedCurrentState()));
    }

    private static String resolveRequestId(HttpServletRequest request) {
        Object attr = request.getAttribute(RequestIdFilter.HEADER_NAME);
        if (attr != null) {
            return attr.toString();
        }
        String mdc = MDC.get(RequestIdFilter.MDC_KEY);
        return mdc != null ? mdc : "";
    }

    public record SkillTagRequest(
            @NotBlank(message = "技能编码不能为空") String skillCode,
            @NotBlank(message = "技能名称不能为空") String skillName,
            @NotBlank(message = "技能类别不能为空") String kindCode
    ) {}

    public record SkillTagUpdateRequest(String skillName, String kindCode, String stateCode) {}

    public record SkillExtractionRequest(
            String modelConfigVersionId,
            String mappingModelConfigVersionId,
            Boolean useModel
    ) {}

    public record SkillCorrectionRequest(
            @NotBlank(message = "目标状态不能为空") String desiredState,
            @NotBlank(message = "原文证据不能为空") String evidence,
            String expectedCurrentState
    ) {}
}
