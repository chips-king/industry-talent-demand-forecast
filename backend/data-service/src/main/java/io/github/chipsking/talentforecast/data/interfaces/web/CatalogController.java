package io.github.chipsking.talentforecast.data.interfaces.web;

import io.github.chipsking.talentforecast.data.application.CatalogService;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class CatalogController {

    private final CatalogService catalogService;

    public CatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping("/regions")
    @PreAuthorize("hasAnyAuthority('posting:read','data_source:read','ingestion:read','dashboard:read')")
    public ResponseEntity<List<CatalogService.RegionView>> listRegions() {
        return ResponseEntity.ok(catalogService.listRegions());
    }

    @PostMapping("/regions")
    @PreAuthorize("hasAuthority('data_source:write')")
    public ResponseEntity<CatalogService.RegionView> createRegion(@Valid @RequestBody RegionRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalogService.createRegion(
                request.parentId(), request.parentCode(), request.regionCode(), request.regionName(), request.regionLevel()));
    }

    @GetMapping("/enterprises")
    @PreAuthorize("hasAnyAuthority('posting:read','data_source:read')")
    public ResponseEntity<PageView<CatalogService.EnterpriseView>> listEnterprises(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(catalogService.listEnterprises(cursor, limit));
    }

    @PostMapping("/enterprises")
    @PreAuthorize("hasAuthority('data_source:write')")
    public ResponseEntity<CatalogService.EnterpriseView> createEnterprise(
            @AuthenticationPrincipal DataAuthPrincipal actor,
            @Valid @RequestBody EnterpriseRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalogService.createEnterprise(
                actor, request.enterpriseName(), request.identityType(), request.identityValue(),
                request.identityBasis(), request.industryCode()));
    }

    @GetMapping("/standard-jobs")
    @PreAuthorize("hasAnyAuthority('posting:read','data_source:read','forecast:read')")
    public ResponseEntity<PageView<CatalogService.StandardJobView>> listStandardJobs(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit) {
        return ResponseEntity.ok(catalogService.listStandardJobs(cursor, limit));
    }

    @PostMapping("/standard-jobs")
    @PreAuthorize("hasAuthority('data_source:write')")
    public ResponseEntity<CatalogService.StandardJobView> createStandardJob(
            @Valid @RequestBody StandardJobRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(catalogService.createStandardJob(request.jobName(), request.classificationCode()));
    }

    @GetMapping("/data-sources")
    @PreAuthorize("hasAuthority('data_source:read')")
    public ResponseEntity<List<CatalogService.DataSourceView>> listDataSources() {
        return ResponseEntity.ok(catalogService.listDataSources());
    }

    @PostMapping("/data-sources")
    @PreAuthorize("hasAuthority('data_source:write')")
    public ResponseEntity<CatalogService.DataSourceView> createDataSource(@Valid @RequestBody DataSourceRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalogService.createDataSource(
                request.sourceKey(), request.sourceName(), request.channel(), request.originRef(), request.complianceBasis()));
    }

    @GetMapping("/ingestion-tasks")
    @PreAuthorize("hasAuthority('ingestion:read')")
    public ResponseEntity<List<CatalogService.IngestionTaskView>> listIngestionTasks() {
        return ResponseEntity.ok(catalogService.listIngestionTasks());
    }

    @PostMapping("/ingestion-tasks")
    @PreAuthorize("hasAuthority('ingestion:write')")
    public ResponseEntity<CatalogService.IngestionTaskView> createIngestionTask(
            @Valid @RequestBody IngestionTaskRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(catalogService.createIngestionTask(
                request.sourceId(), request.methodCode(), request.scheduleRef(), request.incrementalCursor(), request.stateCode()));
    }

    @PutMapping("/ingestion-tasks/{taskId}")
    @PreAuthorize("hasAuthority('ingestion:write')")
    public ResponseEntity<CatalogService.IngestionTaskView> updateIngestionTask(
            @PathVariable long taskId,
            @RequestBody IngestionTaskRequest request) {
        return ResponseEntity.ok(catalogService.updateIngestionTask(
                taskId, request.sourceId(), request.methodCode(), request.scheduleRef(), request.incrementalCursor(), request.stateCode()));
    }

    public record RegionRequest(
            String parentId,
            String parentCode,
            @NotBlank(message = "地区编码不能为空") String regionCode,
            @NotBlank(message = "地区名称不能为空") String regionName,
            @NotBlank(message = "地区层级不能为空") String regionLevel
    ) {}

    public record EnterpriseRequest(
            @NotBlank(message = "企业名称不能为空") String enterpriseName,
            String identityType,
            String identityValue,
            @NotBlank(message = "身份核验依据不能为空") String identityBasis,
            String industryCode
    ) {}

    public record StandardJobRequest(
            @NotBlank(message = "标准岗位名称不能为空") String jobName,
            String classificationCode
    ) {}

    public record DataSourceRequest(
            @NotBlank(message = "来源编码不能为空") String sourceKey,
            @NotBlank(message = "来源名称不能为空") String sourceName,
            @NotBlank(message = "来源渠道不能为空") String channel,
            @NotBlank(message = "来源出处不能为空") String originRef,
            @NotBlank(message = "合规使用依据不能为空") String complianceBasis
    ) {}

    public record IngestionTaskRequest(
            String sourceId,
            String methodCode,
            String scheduleRef,
            String incrementalCursor,
            String stateCode
    ) {}
}
