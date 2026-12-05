package io.github.chipsking.talentforecast.curriculum.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.curriculum.domain.ApiException;
import io.github.chipsking.talentforecast.curriculum.domain.CurriculumAuthPrincipal;
import io.github.chipsking.talentforecast.curriculum.domain.FileStoragePort;
import io.github.chipsking.talentforecast.curriculum.infrastructure.mq.CrossServiceAuditPublisher;
import io.github.chipsking.talentforecast.curriculum.infrastructure.persistence.CurriculumMapper;
import io.github.chipsking.talentforecast.curriculum.infrastructure.redis.RedisIdempotencyService;
import io.github.chipsking.talentforecast.curriculum.interfaces.web.PageView;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

// Implements: SCN-02, REQ-07, REQ-08, AC-07, AC-08, D-08
@Service
public class CurriculumService {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);

    private final CurriculumMapper mapper;
    private final FileStoragePort storagePort;
    private final RedisIdempotencyService idempotencyService;
    private final CrossServiceAuditPublisher auditPublisher;
    private final ObjectMapper objectMapper;

    public CurriculumService(CurriculumMapper mapper,
                             FileStoragePort storagePort,
                             RedisIdempotencyService idempotencyService,
                             CrossServiceAuditPublisher auditPublisher,
                             ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.storagePort = storagePort;
        this.idempotencyService = idempotencyService;
        this.auditPublisher = auditPublisher;
        this.objectMapper = objectMapper;
    }

    public List<CurriculumView> listCurricula(String programIdStr, String programCode) {
        Long programId = parseOptionalLong(programIdStr, "programId");
        byte[] codeBytes = (programCode == null || programCode.isBlank())
                ? null
                : programCode.trim().getBytes(StandardCharsets.UTF_8);
        return mapper.querySchemes(programId, codeBytes).stream()
                .map(this::toCurriculumView)
                .toList();
    }

    @Transactional
    public CurriculumView registerCurriculum(CurriculumAuthPrincipal actor,
                                             String programIdStr,
                                             String schemeName,
                                             String schemeVersion,
                                             List<String> courseIdStrings) {
        long programId = parseRequiredLong(programIdStr, "programId");
        if (mapper.findProgramById(programId) == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROGRAM_NOT_FOUND", "指定专业不存在: " + programId);
        }
        Set<Long> courseIds = new LinkedHashSet<>();
        if (courseIdStrings != null) {
            for (String raw : courseIdStrings) {
                if (raw != null && !raw.isBlank()) {
                    long cid = parseRequiredLong(raw, "courseIds");
                    if (mapper.findCourseById(cid) == null) {
                        throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "课程不存在: " + cid);
                    }
                    courseIds.add(cid);
                }
            }
        }

        CurriculumMapper.NewSchemeRow row = new CurriculumMapper.NewSchemeRow(
                programId,
                schemeName.trim(),
                schemeVersion.trim().getBytes(StandardCharsets.UTF_8)
        );
        try {
            mapper.insertScheme(row);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "CURRICULUM_VERSION_CONFLICT",
                    "同一专业下的课程体系版本号已存在: " + schemeVersion.trim(), ex);
        }
        for (Long cid : courseIds) {
            mapper.insertCurriculumCourse(row.getId(), cid);
        }

        auditPublisher.publish(
                actor.userId(),
                "CURRICULUM_REGISTER",
                "curriculum_scheme:" + row.getId(),
                "SUCCESS",
                "schemeName=" + schemeName.trim() + ", version=" + schemeVersion.trim(),
                true
        );
        return toCurriculumView(mapper.findSchemeById(row.getId()));
    }

    public CourseView getCourse(long courseId) {
        CurriculumMapper.CourseRow course = mapper.findCourseById(courseId);
        if (course == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "课程不存在: " + courseId);
        }
        RevisionView currentRev = null;
        if (course.currentRevisionId() != null) {
            CurriculumMapper.RevisionRow revRow = mapper.findRevisionById(course.currentRevisionId());
            if (revRow != null) {
                currentRev = toRevisionView(revRow);
            }
        }
        return new CourseView(
                String.valueOf(course.id()),
                course.courseCode(),
                course.courseName(),
                course.stateCode(),
                currentRev
        );
    }

    @Transactional
    public RevisionView publishRevision(CurriculumAuthPrincipal actor,
                                        long courseId,
                                        String summary,
                                        String syllabus,
                                        String sourceSubmissionIdStr,
                                        String expectedCurrentRevisionIdStr,
                                        List<KnowledgePointInput> points,
                                        List<ResourceUploadInput> resources) {
        CurriculumMapper.CourseRow course = mapper.findCourseByIdForUpdate(courseId);
        if (course == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "课程不存在: " + courseId);
        }
        Long expectedRevisionId;
        if (expectedCurrentRevisionIdStr != null && !expectedCurrentRevisionIdStr.isBlank()) {
            expectedRevisionId = parseRequiredLong(expectedCurrentRevisionIdStr, "expectedCurrentRevisionId");
        } else if (course.currentRevisionId() == null) {
            expectedRevisionId = null;
        } else {
            throw new ApiException(HttpStatus.CONFLICT, "MISSING_EXPECTED_REVISION_ID",
                    "课程已存在当前生效版本，发布新版本必须提供 expectedCurrentRevisionId 以执行并发冲突校验");
        }
        if (!Objects.equals(course.currentRevisionId(), expectedRevisionId)) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_REVISION_CONFLICT",
                    "课程当前生效版本已发生并发变更，请刷新后重试");
        }
        Long sourceSubmissionId = parseOptionalLong(sourceSubmissionIdStr, "sourceSubmissionId");
        if (sourceSubmissionId != null) {
            CurriculumMapper.SubmissionRow sub = mapper.findSubmissionById(sourceSubmissionId);
            if (sub == null || sub.courseId() != courseId) {
                throw new ApiException(HttpStatus.NOT_FOUND, "SUBMISSION_NOT_FOUND", "来源课程更新建议不存在或不匹配当前课程");
            }
            if (!"APPROVED".equalsIgnoreCase(sub.decisionCode())) {
                throw new ApiException(HttpStatus.CONFLICT, "SUBMISSION_NOT_APPROVED",
                        "仅已审批通过（APPROVED）的课程更新建议可关联发布新版本");
            }
        }

        List<Map<String, Object>> storedResources = new ArrayList<>();
        if (resources != null) {
            for (ResourceUploadInput res : resources) {
                if (res == null || res.resourceKey() == null || res.resourceKey().isBlank()) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RESOURCE_KEY", "课程资料 resourceKey 不能为空");
                }
                Map<String, Object> meta = new LinkedHashMap<>();
                meta.put("resourceKey", res.resourceKey().trim());
                String fileName = (res.fileName() == null || res.fileName().isBlank())
                        ? res.resourceKey().trim() + ".bin"
                        : res.fileName().trim();
                meta.put("fileName", fileName);
                meta.put("contentType", (res.contentType() == null || res.contentType().isBlank())
                        ? "application/octet-stream"
                        : res.contentType().trim());

                if (res.base64Content() != null && !res.base64Content().isBlank()) {
                    byte[] decoded;
                    try {
                        decoded = Base64.getDecoder().decode(res.base64Content().trim());
                    } catch (IllegalArgumentException ex) {
                        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BASE64", "资料文件内容 Base64 编码无效", ex);
                    }
                    String storagePath = storagePort.store("courses/" + courseId, fileName, decoded);
                    meta.put("storagePath", storagePath);
                } else if (res.inlineContent() != null) {
                    meta.put("inlineContent", res.inlineContent());
                } else {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_RESOURCE_CONTENT", "课程资料必须提供文件内容");
                }
                storedResources.add(meta);
            }
        }

        Map<String, Object> contentDoc = new LinkedHashMap<>();
        contentDoc.put("summary", summary == null ? "" : summary.trim());
        contentDoc.put("syllabus", syllabus == null ? "" : syllabus.trim());
        contentDoc.put("resources", storedResources);

        LocalDateTime now = LocalDateTime.now(CHINA_OFFSET);
        int revisionNo = mapper.nextRevisionNo(courseId);
        CurriculumMapper.NewRevisionRow revRow = new CurriculumMapper.NewRevisionRow(
                courseId, sourceSubmissionId, revisionNo, writeJson(contentDoc), now);
        try {
            mapper.insertRevision(revRow);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_REVISION_CONFLICT",
                    "课程当前生效版本已发生并发变更，请刷新后重试", ex);
        }

        if (points != null) {
            for (KnowledgePointInput kp : points) {
                if (kp != null && kp.pointName() != null && !kp.pointName().isBlank()) {
                    mapper.insertKnowledgePoint(new CurriculumMapper.NewKnowledgePointRow(
                            revRow.getId(), kp.pointName().trim(), kp.content() == null ? "" : kp.content().trim()));
                }
            }
        }

        int updated = mapper.updateCurrentRevisionOptimistic(courseId, expectedRevisionId, revRow.getId());
        if (updated == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_REVISION_CONFLICT",
                    "课程当前生效版本已发生并发变更，请刷新后重试");
        }
        auditPublisher.publish(
                actor.userId(),
                "COURSE_REVISION_CREATE",
                "course:" + courseId + "/revision:" + revRow.getId(),
                "SUCCESS",
                "revisionNo=" + revisionNo + ", resourceCount=" + storedResources.size(),
                true
        );
        return toRevisionView(mapper.findRevisionById(revRow.getId()));
    }

    public DownloadedResource downloadRevisionResource(CurriculumAuthPrincipal actor,
                                                     long courseId,
                                                     long revisionId,
                                                     String resourceKey) {
        CurriculumMapper.RevisionRow rev = mapper.findRevisionById(revisionId);
        if (rev == null || rev.courseId() != courseId) {
            throw new ApiException(HttpStatus.NOT_FOUND, "REVISION_NOT_FOUND", "指定课程版本不存在");
        }
        JsonNode doc = readJson(rev.content());
        JsonNode resourcesNode = doc.path("resources");
        if (!resourcesNode.isArray()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "该版本未登记可下载资料: " + resourceKey);
        }

        for (JsonNode item : resourcesNode) {
            if (resourceKey.equals(item.path("resourceKey").asText())) {
                String fileName = item.path("fileName").asText(resourceKey + ".bin");
                String contentType = item.path("contentType").asText("application/octet-stream");
                byte[] bytes;
                if (item.hasNonNull("storagePath") && !item.get("storagePath").asText().isBlank()) {
                    bytes = storagePort.readBytes(item.get("storagePath").asText());
                } else if (item.hasNonNull("inlineContent")) {
                    bytes = item.get("inlineContent").asText("").getBytes(StandardCharsets.UTF_8);
                } else {
                    throw new ApiException(HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "课程资料内容缺失");
                }
                auditPublisher.publish(
                        actor.userId(),
                        "COURSE_RESOURCE_DOWNLOAD",
                        "course:" + courseId + "/revision:" + revisionId + "/resource:" + resourceKey,
                        "SUCCESS",
                        "fileName=" + fileName + ", bytes=" + bytes.length,
                        false
                );
                return new DownloadedResource(fileName, contentType, bytes);
            }
        }
        throw new ApiException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "课程资料不存在: " + resourceKey);
    }

    public PageView<SubmissionView> listSubmissions(String courseIdStr, String cursorStr, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        Long courseId = parseOptionalLong(courseIdStr, "courseId");
        Long cursor = parseOptionalLong(cursorStr, "cursor");
        List<CurriculumMapper.SubmissionRow> rows = mapper.querySubmissions(courseId, cursor, safeLimit + 1);
        boolean hasMore = rows.size() > safeLimit;
        List<CurriculumMapper.SubmissionRow> pageRows = hasMore ? rows.subList(0, safeLimit) : rows;
        String nextCursor = hasMore ? String.valueOf(pageRows.get(pageRows.size() - 1).id()) : null;
        long total = mapper.countSubmissions(courseId);
        return new PageView<>(pageRows.stream().map(this::toSubmissionView).toList(), nextCursor, total);
    }

    public SubmissionView getSubmission(long submissionId) {
        CurriculumMapper.SubmissionRow row = mapper.findSubmissionById(submissionId);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SUBMISSION_NOT_FOUND", "课程更新建议不存在: " + submissionId);
        }
        return toSubmissionView(row);
    }

    public SubmissionView submitCourseUpdate(CurriculumAuthPrincipal actor,
                                             String idempotencyKey,
                                             String courseIdStr,
                                             String previousSubmissionIdStr,
                                             String proposalContent) {
        String digest = (courseIdStr == null ? "" : courseIdStr.trim()) + "|"
                + (previousSubmissionIdStr == null ? "" : previousSubmissionIdStr.trim()) + "|"
                + (proposalContent == null ? "" : proposalContent.trim());
        return idempotencyService.executeIdempotent(
                "course_submission",
                actor.userId(),
                idempotencyKey,
                digest,
                SubmissionView.class,
                () -> doCreateSubmission(actor, courseIdStr, previousSubmissionIdStr, proposalContent)
        );
    }

    @Transactional
    protected SubmissionView doCreateSubmission(CurriculumAuthPrincipal actor,
                                                String courseIdStr,
                                                String previousSubmissionIdStr,
                                                String proposalContent) {
        long courseId = parseRequiredLong(courseIdStr, "courseId");
        if (mapper.findCourseById(courseId) == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "课程不存在: " + courseId);
        }
        Long previousId = parseOptionalLong(previousSubmissionIdStr, "previousSubmissionId");
        if (previousId != null) {
            CurriculumMapper.SubmissionRow prev = mapper.findSubmissionById(previousId);
            if (prev == null) {
                throw new ApiException(HttpStatus.NOT_FOUND, "PREVIOUS_SUBMISSION_NOT_FOUND", "关联的原提交记录不存在: " + previousId);
            }
            if (prev.courseId() != courseId) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "SUBMISSION_COURSE_MISMATCH", "重提必须关联同一课程的原退回记录");
            }
            if (!"REJECTED".equalsIgnoreCase(prev.decisionCode())) {
                throw new ApiException(HttpStatus.CONFLICT, "RESUBMISSION_REQUIRES_REJECTED",
                        "仅已被退回（REJECTED）的课程更新建议允许发起重提");
            }
        }

        LocalDateTime now = LocalDateTime.now(CHINA_OFFSET);
        CurriculumMapper.NewSubmissionRow row = new CurriculumMapper.NewSubmissionRow(
                courseId, previousId, actor.userId(), proposalContent.trim(), now);
        try {
            mapper.insertSubmission(row);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_RESUBMISSION",
                    "同一退回提交仅允许重提一次: previousSubmissionId=" + previousId, ex);
        }

        auditPublisher.publish(
                actor.userId(),
                "COURSE_SUBMISSION_CREATE",
                "course_update_submission:" + row.getId(),
                "SUCCESS",
                "courseId=" + courseId + ", previousSubmissionId=" + previousId,
                true
        );
        return toSubmissionView(mapper.findSubmissionById(row.getId()));
    }

    @Transactional
    public SubmissionView reviewSubmission(CurriculumAuthPrincipal actor,
                                           long submissionId,
                                           String decisionRaw,
                                           String reason) {
        CurriculumMapper.SubmissionRow sub = mapper.findSubmissionById(submissionId);
        if (sub == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "SUBMISSION_NOT_FOUND", "课程更新建议不存在: " + submissionId);
        }
        if (actor.userId() == sub.submitterId()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SELF_REVIEW_FORBIDDEN", "提交人与审批人不能为同一账号");
        }
        String decision = normalizeDecision(decisionRaw);
        LocalDateTime now = LocalDateTime.now(CHINA_OFFSET);
        try {
            mapper.insertSubmissionReview(submissionId, actor.userId(), decision,
                    reason == null ? null : reason.trim(), now);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "SUBMISSION_ALREADY_REVIEWED",
                    "该课程更新建议已完成审批，不可重复审批", ex);
        }

        // Decoupled from course.current_revision_id per AC-08
        auditPublisher.publish(
                actor.userId(),
                "COURSE_SUBMISSION_REVIEW",
                "course_update_submission:" + submissionId,
                decision,
                "reason=" + (reason == null ? "" : reason.trim()),
                true
        );
        return toSubmissionView(mapper.findSubmissionById(submissionId));
    }

    private CurriculumView toCurriculumView(CurriculumMapper.SchemeRow row) {
        List<CourseSummaryView> courses = mapper.findCoursesBySchemeId(row.id()).stream()
                .map(c -> new CourseSummaryView(
                        String.valueOf(c.id()),
                        c.courseCode(),
                        c.courseName(),
                        c.stateCode(),
                        c.currentRevisionId() == null ? null : String.valueOf(c.currentRevisionId())
                ))
                .toList();
        return new CurriculumView(
                String.valueOf(row.id()),
                String.valueOf(row.programId()),
                row.programCode(),
                row.programName(),
                row.directionName(),
                row.schemeName(),
                row.schemeVersion(),
                courses
        );
    }

    private RevisionView toRevisionView(CurriculumMapper.RevisionRow rev) {
        JsonNode doc = readJson(rev.content());
        List<ResourceMetaView> resources = new ArrayList<>();
        JsonNode resArray = doc.path("resources");
        if (resArray.isArray()) {
            for (JsonNode item : resArray) {
                resources.add(new ResourceMetaView(
                        item.path("resourceKey").asText(),
                        item.path("fileName").asText(),
                        item.path("contentType").asText("application/octet-stream")
                ));
            }
        }
        List<KnowledgePointView> points = mapper.findKnowledgePointsByRevisionId(rev.id()).stream()
                .map(kp -> new KnowledgePointView(String.valueOf(kp.id()), kp.pointName(), kp.content()))
                .toList();
        return new RevisionView(
                String.valueOf(rev.id()),
                rev.revisionNo(),
                doc.path("summary").asText(""),
                doc.path("syllabus").asText(""),
                rev.effectiveAt() == null ? null : OffsetDateTime.of(rev.effectiveAt(), CHINA_OFFSET),
                resources,
                points
        );
    }

    private SubmissionView toSubmissionView(CurriculumMapper.SubmissionRow row) {
        String reviewStatus = row.decisionCode() == null ? "PENDING" : row.decisionCode();
        return new SubmissionView(
                String.valueOf(row.id()),
                String.valueOf(row.courseId()),
                row.courseCode(),
                row.courseName(),
                row.previousSubmissionId() == null ? null : String.valueOf(row.previousSubmissionId()),
                String.valueOf(row.submitterId()),
                row.proposalContent(),
                OffsetDateTime.of(row.submittedAt(), CHINA_OFFSET),
                reviewStatus,
                row.reviewerId() == null ? null : String.valueOf(row.reviewerId()),
                row.reason(),
                row.reviewedAt() == null ? null : OffsetDateTime.of(row.reviewedAt(), CHINA_OFFSET)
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
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SERIALIZATION_ERROR", "课程版本内容序列化失败", ex);
        }
    }

    private static String normalizeDecision(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REVIEW_DECISION", "审批决定不能为空");
        }
        String up = raw.trim().toUpperCase(Locale.ROOT);
        if ("APPROVE".equals(up) || "APPROVED".equals(up)) return "APPROVED";
        if ("REJECT".equals(up) || "REJECTED".equals(up)) return "REJECTED";
        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REVIEW_DECISION", "decision 必须为 APPROVED 或 REJECTED");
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

    public record KnowledgePointInput(String pointName, String content) {}

    public record ResourceUploadInput(String resourceKey, String fileName, String contentType,
                                      String base64Content, String inlineContent) {}

    public record CourseSummaryView(String courseId, String courseCode, String courseName,
                                    String stateCode, String currentRevisionId) {}

    public record CurriculumView(String schemeId, String programId, String programCode, String programName,
                                 String directionName, String schemeName, String schemeVersion,
                                 List<CourseSummaryView> courses) {}

    public record ResourceMetaView(String resourceKey, String fileName, String contentType) {}

    public record KnowledgePointView(String pointId, String pointName, String content) {}

    public record RevisionView(String revisionId, int revisionNo, String summary, String syllabus,
                               OffsetDateTime effectiveAt, List<ResourceMetaView> resources,
                               List<KnowledgePointView> knowledgeSkillPoints) {}

    public record CourseView(String courseId, String courseCode, String courseName,
                             String stateCode, RevisionView currentRevision) {}

    public record SubmissionView(String submissionId, String courseId, String courseCode, String courseName,
                                 String previousSubmissionId, String submitterId, String proposalContent,
                                 OffsetDateTime submittedAt, String reviewStatus, String reviewerId,
                                 String reason, OffsetDateTime reviewedAt) {}

    public record DownloadedResource(String fileName, String contentType, byte[] content) {}
}
