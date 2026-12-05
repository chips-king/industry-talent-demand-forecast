package io.github.chipsking.talentforecast.curriculum.interfaces.web;

import io.github.chipsking.talentforecast.curriculum.application.CurriculumService;
import io.github.chipsking.talentforecast.curriculum.domain.CurriculumAuthPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class CurriculumController {

    private final CurriculumService curriculumService;

    public CurriculumController(CurriculumService curriculumService) {
        this.curriculumService = curriculumService;
    }

    @GetMapping("/curricula")
    @PreAuthorize("hasAuthority('curriculum:read')")
    public ResponseEntity<List<CurriculumService.CurriculumView>> listCurricula(
            @RequestParam(required = false) String programId,
            @RequestParam(required = false) String programCode) {
        return ResponseEntity.ok(curriculumService.listCurricula(programId, programCode));
    }

    @PostMapping("/curricula")
    @PreAuthorize("hasAuthority('curriculum:write')")
    public ResponseEntity<CurriculumService.CurriculumView> registerCurriculum(
            @AuthenticationPrincipal CurriculumAuthPrincipal actor,
            @Valid @RequestBody CurriculumRegistrationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                curriculumService.registerCurriculum(
                        actor, request.programId(), request.schemeName(), request.schemeVersion(), request.courseIds())
        );
    }

    @GetMapping("/courses/{courseId}")
    @PreAuthorize("hasAuthority('course:read')")
    public ResponseEntity<CurriculumService.CourseView> getCourse(@PathVariable long courseId) {
        return ResponseEntity.ok(curriculumService.getCourse(courseId));
    }

    @PostMapping("/courses/{courseId}/revisions")
    @PreAuthorize("hasAuthority('course_revision:write')")
    public ResponseEntity<CurriculumService.RevisionView> publishRevision(
            @AuthenticationPrincipal CurriculumAuthPrincipal actor,
            @PathVariable long courseId,
            @Valid @RequestBody CourseRevisionRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                curriculumService.publishRevision(
                        actor,
                        courseId,
                        request.summary(),
                        request.syllabus(),
                        request.sourceSubmissionId(),
                        request.expectedCurrentRevisionId(),
                        request.knowledgeSkillPoints(),
                        request.resources()
                )
        );
    }

    @GetMapping("/courses/{courseId}/revisions/{revisionId}/resources/{resourceKey}/download")
    @PreAuthorize("hasAuthority('resource:download')")
    public ResponseEntity<byte[]> downloadResource(
            @AuthenticationPrincipal CurriculumAuthPrincipal actor,
            @PathVariable long courseId,
            @PathVariable long revisionId,
            @PathVariable String resourceKey) {
        CurriculumService.DownloadedResource res = curriculumService.downloadRevisionResource(
                actor, courseId, revisionId, resourceKey);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(res.contentType()));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(res.fileName(), StandardCharsets.UTF_8)
                .build());
        return new ResponseEntity<>(res.content(), headers, HttpStatus.OK);
    }

    @GetMapping("/course-update-submissions")
    @PreAuthorize("hasAuthority('course_submission:read')")
    public ResponseEntity<PageView<CurriculumService.SubmissionView>> listSubmissions(
            @RequestParam(required = false) String courseId,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(curriculumService.listSubmissions(courseId, cursor, limit));
    }

    @PostMapping("/course-update-submissions")
    @PreAuthorize("hasAuthority('course_submission:write')")
    public ResponseEntity<CurriculumService.SubmissionView> submitUpdate(
            @AuthenticationPrincipal CurriculumAuthPrincipal actor,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CourseUpdateSubmissionRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                curriculumService.submitCourseUpdate(
                        actor,
                        idempotencyKey,
                        request.courseId(),
                        request.previousSubmissionId(),
                        request.proposalContent()
                )
        );
    }

    @GetMapping("/course-update-submissions/{submissionId}")
    @PreAuthorize("hasAuthority('course_submission:read')")
    public ResponseEntity<CurriculumService.SubmissionView> getSubmission(@PathVariable long submissionId) {
        return ResponseEntity.ok(curriculumService.getSubmission(submissionId));
    }

    @PutMapping("/course-update-submissions/{submissionId}/review")
    @PreAuthorize("hasAuthority('course_submission:review')")
    public ResponseEntity<CurriculumService.SubmissionView> reviewSubmission(
            @AuthenticationPrincipal CurriculumAuthPrincipal actor,
            @PathVariable long submissionId,
            @Valid @RequestBody CourseUpdateReviewRequest request) {
        return ResponseEntity.ok(curriculumService.reviewSubmission(
                actor, submissionId, request.decision(), request.reason()));
    }

    public record CurriculumRegistrationRequest(
            @NotBlank(message = "专业标识不能为空") String programId,
            @NotBlank(message = "课程体系名称不能为空") String schemeName,
            @NotBlank(message = "课程体系版本号不能为空") String schemeVersion,
            List<String> courseIds
    ) {}

    public record CourseRevisionRequest(
            @NotBlank(message = "修订摘要不能为空") String summary,
            String syllabus,
            String sourceSubmissionId,
            String expectedCurrentRevisionId,
            List<CurriculumService.KnowledgePointInput> knowledgeSkillPoints,
            List<CurriculumService.ResourceUploadInput> resources
    ) {}

    public record CourseUpdateSubmissionRequest(
            @NotBlank(message = "课程标识不能为空") String courseId,
            String previousSubmissionId,
            @NotBlank(message = "课程更新建议内容不能为空") String proposalContent
    ) {}

    public record CourseUpdateReviewRequest(
            @NotBlank(message = "审批决定不能为空") String decision,
            String reason
    ) {}
}
