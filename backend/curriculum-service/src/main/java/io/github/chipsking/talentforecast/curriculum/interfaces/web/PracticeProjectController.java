package io.github.chipsking.talentforecast.curriculum.interfaces.web;

import io.github.chipsking.talentforecast.curriculum.application.CurriculumService;
import io.github.chipsking.talentforecast.curriculum.application.PracticeProjectService;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/v1/practice-projects")
public class PracticeProjectController {

    private final PracticeProjectService service;

    public PracticeProjectController(PracticeProjectService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('practice_project:read')")
    public ResponseEntity<PracticeProjectService.PracticeProjectListView> listProjects(
            @RequestParam(required = false) String programId,
            @RequestParam(required = false) String stageCode,
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(service.listProjects(programId, stageCode, cursor, limit));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('practice_project:write')")
    public ResponseEntity<PracticeProjectService.PracticeProjectView> createProject(
            @AuthenticationPrincipal CurriculumAuthPrincipal actor,
            @Valid @RequestBody PracticeProjectRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                service.createProject(
                        actor,
                        request.programId(),
                        request.projectName(),
                        request.caseContent(),
                        request.stageCodes(),
                        request.referencedSkillIds(),
                        request.referencedForecastRunId(),
                        request.resources()
                )
        );
    }

    @GetMapping("/{projectId}/resources/{resourceId}/download")
    @PreAuthorize("hasAuthority('resource:download')")
    public ResponseEntity<byte[]> downloadResource(
            @AuthenticationPrincipal CurriculumAuthPrincipal actor,
            @PathVariable long projectId,
            @PathVariable long resourceId) {
        CurriculumService.DownloadedResource res = service.downloadResource(actor, projectId, resourceId);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(res.contentType()));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(res.fileName(), StandardCharsets.UTF_8)
                .build());
        return new ResponseEntity<>(res.content(), headers, HttpStatus.OK);
    }

    public record PracticeProjectRequest(
            @NotBlank(message = "专业标识不能为空") String programId,
            @NotBlank(message = "实践项目名称不能为空") String projectName,
            @NotBlank(message = "项目案例说明不能为空") String caseContent,
            List<String> stageCodes,
            List<String> referencedSkillIds,
            String referencedForecastRunId,
            List<PracticeProjectService.PracticeResourceInput> resources
    ) {}
}
