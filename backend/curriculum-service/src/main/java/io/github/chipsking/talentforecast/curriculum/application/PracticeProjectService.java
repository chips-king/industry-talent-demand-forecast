package io.github.chipsking.talentforecast.curriculum.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.curriculum.domain.ApiException;
import io.github.chipsking.talentforecast.curriculum.domain.CurriculumAuthPrincipal;
import io.github.chipsking.talentforecast.curriculum.domain.FileStoragePort;
import io.github.chipsking.talentforecast.curriculum.infrastructure.client.ExternalEvidenceClient;
import io.github.chipsking.talentforecast.curriculum.infrastructure.mq.CrossServiceAuditPublisher;
import io.github.chipsking.talentforecast.curriculum.infrastructure.persistence.PracticeProjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// Implements: SCN-03, REQ-09, AC-09
@Service
public class PracticeProjectService {

    private final PracticeProjectMapper mapper;
    private final ExternalEvidenceClient evidenceClient;
    private final FileStoragePort storagePort;
    private final CrossServiceAuditPublisher auditPublisher;
    private final ObjectMapper objectMapper;

    public PracticeProjectService(PracticeProjectMapper mapper,
                                  ExternalEvidenceClient evidenceClient,
                                  FileStoragePort storagePort,
                                  CrossServiceAuditPublisher auditPublisher,
                                  ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.evidenceClient = evidenceClient;
        this.storagePort = storagePort;
        this.auditPublisher = auditPublisher;
        this.objectMapper = objectMapper;
    }

    public PracticeProjectListView listProjects(String programIdStr, String stageCode, String cursorStr, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        Long programId = parseOptionalLong(programIdStr, "programId");
        Long cursor = parseOptionalLong(cursorStr, "cursor");
        byte[] stageCodeBytes = (stageCode == null || stageCode.isBlank())
                ? null
                : stageCode.trim().toUpperCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8);

        List<PracticeProjectMapper.ProjectRow> rows = mapper.queryProjects(programId, stageCodeBytes, cursor, safeLimit + 1);
        boolean hasMore = rows.size() > safeLimit;
        List<PracticeProjectMapper.ProjectRow> pageRows = hasMore ? rows.subList(0, safeLimit) : rows;
        String nextCursor = hasMore ? String.valueOf(pageRows.get(pageRows.size() - 1).id()) : null;
        long total = mapper.countProjects(programId, stageCodeBytes);

        List<PracticeProjectView> items = pageRows.stream().map(this::toView).toList();
        List<StageCoverageItem> stageItems = mapper.queryStageCoverage(programId).stream()
                .map(s -> new StageCoverageItem(s.stageCode(), s.stageName(), s.projectCount() > 0, s.projectCount()))
                .toList();
        long coveredCount = stageItems.stream().filter(StageCoverageItem::covered).count();
        long requiredCount = stageItems.size();
        StageCoverageView coverage = new StageCoverageView(
                stageItems, coveredCount, requiredCount, requiredCount > 0 && coveredCount >= requiredCount);

        return new PracticeProjectListView(items, nextCursor, total, coverage);
    }

    @Transactional
    public PracticeProjectView createProject(CurriculumAuthPrincipal actor,
                                             String programIdStr,
                                             String projectName,
                                             String caseContent,
                                             List<String> stageCodes,
                                             List<String> referencedSkillIdStrings,
                                             String referencedForecastRunIdStr,
                                             List<PracticeResourceInput> resources) {
        long programId = parseRequiredLong(programIdStr, "programId");
        if (mapper.findProgramId(programId) == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROGRAM_NOT_FOUND", "指定专业不存在: " + programId);
        }

        if (stageCodes == null || stageCodes.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MISSING_ENGINEERING_STAGE",
                    "实践项目必须至少关联一个标准软件工程环节");
        }
        List<PracticeProjectMapper.StageRow> resolvedStages = new ArrayList<>();
        Set<String> seenStageCodes = new LinkedHashSet<>();
        for (String code : stageCodes) {
            if (code == null || code.isBlank()) {
                continue;
            }
            String norm = code.trim().toUpperCase(Locale.ROOT);
            if (!seenStageCodes.add(norm)) {
                continue;
            }
            PracticeProjectMapper.StageRow stage = mapper.findStageByCode(norm.getBytes(StandardCharsets.UTF_8));
            if (stage == null) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_ENGINEERING_STAGE",
                        "未定义的软件工程环节编码: " + norm);
            }
            resolvedStages.add(stage);
        }
        if (resolvedStages.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MISSING_ENGINEERING_STAGE",
                    "实践项目必须至少关联一个有效软件工程环节");
        }

        List<String> verifiedSkillIds = new ArrayList<>();
        if (referencedSkillIdStrings != null) {
            for (String rawSkillId : referencedSkillIdStrings) {
                if (rawSkillId != null && !rawSkillId.isBlank()) {
                    long sid = parseRequiredLong(rawSkillId, "referencedSkillIds");
                    evidenceClient.verifySkillTagExists(sid);
                    verifiedSkillIds.add(String.valueOf(sid));
                }
            }
        }

        String verifiedRunId = null;
        if (referencedForecastRunIdStr != null && !referencedForecastRunIdStr.isBlank()) {
            long runId = parseRequiredLong(referencedForecastRunIdStr, "referencedForecastRunId");
            evidenceClient.verifyForecastRunExists(runId);
            verifiedRunId = String.valueOf(runId);
        }

        Map<String, Object> caseDoc = new LinkedHashMap<>();
        caseDoc.put("caseContent", caseContent.trim());
        caseDoc.put("referencedSkillIds", verifiedSkillIds);
        caseDoc.put("referencedForecastRunId", verifiedRunId);

        PracticeProjectMapper.NewProjectRow row = new PracticeProjectMapper.NewProjectRow(
                programId, projectName.trim(), writeJson(caseDoc));
        mapper.insertProject(row);

        for (PracticeProjectMapper.StageRow stage : resolvedStages) {
            mapper.insertProjectStage(row.getId(), stage.id());
        }

        if (resources != null) {
            for (PracticeResourceInput res : resources) {
                if (res == null || res.resourceName() == null || res.resourceName().isBlank()) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RESOURCE_NAME", "实践资源名称不能为空");
                }
                String fileName = (res.fileName() == null || res.fileName().isBlank())
                        ? res.resourceName().trim()
                        : res.fileName().trim();
                String contentType = (res.contentType() == null || res.contentType().isBlank())
                        ? "application/octet-stream"
                        : res.contentType().trim();

                Map<String, Object> refDoc = new LinkedHashMap<>();
                refDoc.put("fileName", fileName);
                refDoc.put("contentType", contentType);
                if (res.base64Content() != null && !res.base64Content().isBlank()) {
                    byte[] bytes;
                    try {
                        bytes = Base64.getDecoder().decode(res.base64Content().trim());
                    } catch (IllegalArgumentException ex) {
                        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BASE64", "实践资源 Base64 内容无效", ex);
                    }
                    String storagePath = storagePort.store("practice-projects/" + row.getId(), fileName, bytes);
                    refDoc.put("storagePath", storagePath);
                } else if (res.inlineContent() != null) {
                    refDoc.put("inlineContent", res.inlineContent());
                } else {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_RESOURCE_CONTENT", "实践资源必须提供文件内容");
                }

                mapper.insertResource(new PracticeProjectMapper.NewResourceRow(
                        row.getId(), res.resourceName().trim(), writeJson(refDoc)));
            }
        }

        auditPublisher.publish(
                actor.userId(),
                "PRACTICE_PROJECT_CREATE",
                "practice_project:" + row.getId(),
                "SUCCESS",
                "projectName=" + projectName.trim() + ", stages=" + seenStageCodes,
                true
        );
        return toView(mapper.findProjectById(row.getId()));
    }

    public CurriculumService.DownloadedResource downloadResource(CurriculumAuthPrincipal actor,
                                                                 long projectId,
                                                                 long resourceId) {
        PracticeProjectMapper.ResourceRow resource = mapper.findResourceById(resourceId);
        if (resource == null || resource.projectId() != projectId) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PRACTICE_RESOURCE_NOT_FOUND",
                    "指定实践项目资源不存在: projectId=" + projectId + ", resourceId=" + resourceId);
        }
        JsonNode ref = readJson(resource.resourceRef());
        String fileName = ref.path("fileName").asText(resource.resourceName());
        String contentType = ref.path("contentType").asText("application/octet-stream");
        byte[] bytes;
        if (ref.hasNonNull("storagePath") && !ref.get("storagePath").asText().isBlank()) {
            bytes = storagePort.readBytes(ref.get("storagePath").asText());
        } else if (ref.hasNonNull("inlineContent")) {
            bytes = ref.get("inlineContent").asText("").getBytes(StandardCharsets.UTF_8);
        } else {
            throw new ApiException(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "实践资源文件内容缺失");
        }

        auditPublisher.publish(
                actor.userId(),
                "PRACTICE_RESOURCE_DOWNLOAD",
                "practice_project:" + projectId + "/resource:" + resourceId,
                "SUCCESS",
                "fileName=" + fileName + ", bytes=" + bytes.length,
                false
        );
        return new CurriculumService.DownloadedResource(fileName, contentType, bytes);
    }

    private PracticeProjectView toView(PracticeProjectMapper.ProjectRow row) {
        JsonNode caseDoc = readJson(row.caseContent());
        String caseText = caseDoc.has("caseContent")
                ? caseDoc.get("caseContent").asText("")
                : caseDoc.has("summary") ? caseDoc.get("summary").asText("") : row.caseContent();
        List<String> skillIds = new ArrayList<>();
        if (caseDoc.path("referencedSkillIds").isArray()) {
            caseDoc.path("referencedSkillIds").forEach(n -> skillIds.add(n.asText()));
        }
        String runId = caseDoc.hasNonNull("referencedForecastRunId")
                ? caseDoc.get("referencedForecastRunId").asText(null)
                : null;

        List<String> stages = mapper.findStageCodesByProjectId(row.id());
        List<PracticeResourceView> resources = mapper.findResourcesByProjectId(row.id()).stream()
                .map(r -> new PracticeResourceView(String.valueOf(r.id()), r.resourceName(), r.stateCode()))
                .toList();

        return new PracticeProjectView(
                String.valueOf(row.id()),
                String.valueOf(row.programId()),
                row.programCode(),
                row.programName(),
                row.projectName(),
                caseText,
                skillIds,
                runId,
                row.stateCode(),
                stages,
                resources
        );
    }

    private JsonNode readJson(String raw) {
        try {
            return objectMapper.readTree(raw);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private String writeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SERIALIZATION_ERROR", "实践项目数据序列化失败", ex);
        }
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

    public record PracticeResourceInput(String resourceName, String fileName, String contentType,
                                        String base64Content, String inlineContent) {}

    public record PracticeResourceView(String resourceId, String resourceName, String stateCode) {}

    public record PracticeProjectView(
            String projectId,
            String programId,
            String programCode,
            String programName,
            String projectName,
            String caseContent,
            List<String> referencedSkillIds,
            String referencedForecastRunId,
            String stateCode,
            List<String> stageCodes,
            List<PracticeResourceView> resources
    ) {}

    public record StageCoverageItem(String stageCode, String stageName, boolean covered, long projectCount) {}

    public record StageCoverageView(List<StageCoverageItem> requiredStages,
                                    long coveredStageCount,
                                    long requiredStageCount,
                                    boolean allStagesCovered) {}

    public record PracticeProjectListView(List<PracticeProjectView> items,
                                          String nextCursor,
                                          long total,
                                          StageCoverageView stageCoverage) {}
}
