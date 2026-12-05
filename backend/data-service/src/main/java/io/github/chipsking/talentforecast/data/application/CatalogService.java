package io.github.chipsking.talentforecast.data.application;

import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.domain.DataAuthPrincipal;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.CatalogMapper;
import io.github.chipsking.talentforecast.data.interfaces.web.PageView;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

// Implements: REQ-01, REQ-03, AC-01
@Service
public class CatalogService {

    private static final Set<String> ALLOWED_METHODS = Set.of(
            "COLLECT", "TEMPLATE_IMPORT", "API_CONNECTOR", "SCHEDULED", "INCREMENTAL", "MANUAL_ENTRY"
    );
    private static final Set<String> ALLOWED_STATES = Set.of("ACTIVE", "DISABLED", "ARCHIVED");

    private final CatalogMapper catalogMapper;

    public CatalogService(CatalogMapper catalogMapper) {
        this.catalogMapper = catalogMapper;
    }

    public List<RegionView> listRegions() {
        return catalogMapper.findAllRegions().stream()
                .map(r -> new RegionView(
                        String.valueOf(r.id()),
                        r.parentId() == null ? null : String.valueOf(r.parentId()),
                        r.regionCode(),
                        r.regionName(),
                        r.regionLevel()
                ))
                .toList();
    }

    @Transactional
    public RegionView createRegion(String parentIdStr, String parentCode, String regionCode, String regionName, String regionLevel) {
        String level = regionLevel.trim().toUpperCase();
        if (!"PROVINCE".equals(level) && !"CITY".equals(level)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REGION_LEVEL", "regionLevel 仅支持 PROVINCE 或 CITY");
        }
        Long parentId = null;
        if ("CITY".equals(level)) {
            CatalogMapper.RegionRow parent = resolveParentProvince(parentIdStr, parentCode);
            if (parent == null || !"PROVINCE".equals(parent.regionLevel())) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_REGION_HIERARCHY", "市级地区必须归属有效省级行政区");
            }
            parentId = parent.id();
        }
        CatalogMapper.NewRegionRow row = new CatalogMapper.NewRegionRow(
                parentId,
                regionCode.trim().getBytes(StandardCharsets.UTF_8),
                regionName.trim(),
                level
        );
        try {
            catalogMapper.insertRegion(row);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_REGION_CODE", "地区编码已存在: " + regionCode.trim());
        }
        return new RegionView(String.valueOf(row.getId()), parentId == null ? null : String.valueOf(parentId),
                regionCode.trim(), row.getRegionName(), level);
    }

    public PageView<EnterpriseView> listEnterprises(String cursorStr, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        Long cursor = parseOptionalLong(cursorStr, "cursor");
        List<CatalogMapper.EnterpriseRow> rows = catalogMapper.findEnterprisesPage(cursor, safeLimit + 1);
        boolean hasMore = rows.size() > safeLimit;
        List<CatalogMapper.EnterpriseRow> page = hasMore ? rows.subList(0, safeLimit) : rows;
        String nextCursor = hasMore ? String.valueOf(page.get(page.size() - 1).id()) : null;
        List<EnterpriseView> items = page.stream()
                .map(e -> new EnterpriseView(
                        String.valueOf(e.id()),
                        e.enterpriseName(),
                        e.identityType(),
                        e.identityValue(),
                        e.identityBasis(),
                        e.verifiedByUserId() == null ? null : String.valueOf(e.verifiedByUserId()),
                        e.industryCode(),
                        e.stateCode()
                ))
                .toList();
        return new PageView<>(items, nextCursor, catalogMapper.countEnterprises());
    }

    @Transactional
    public EnterpriseView createEnterprise(DataAuthPrincipal actor,
                                           String enterpriseName,
                                           String identityType,
                                           String identityValue,
                                           String identityBasis,
                                           String industryCode) {
        String normType = trimOrNull(identityType);
        String normVal = trimOrNull(identityValue);
        if ((normType == null) != (normVal == null)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_ENTERPRISE_IDENTITY",
                    "企业核验标识类型与标识值须成对填写或同时留空");
        }
        CatalogMapper.NewEnterpriseRow row = new CatalogMapper.NewEnterpriseRow(
                enterpriseName.trim(),
                normType == null ? null : normType.getBytes(StandardCharsets.UTF_8),
                normVal == null ? null : normVal.getBytes(StandardCharsets.UTF_8),
                identityBasis.trim(),
                actor == null ? null : actor.userId(),
                trimOrNull(industryCode),
                "ACTIVE"
        );
        try {
            catalogMapper.insertEnterprise(row);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_ENTERPRISE_IDENTITY", "该企业已核验标识已存在");
        }
        return new EnterpriseView(
                String.valueOf(row.getId()),
                row.getEnterpriseName(),
                normType,
                normVal,
                row.getIdentityBasis(),
                row.getVerifiedByUserId() == null ? null : String.valueOf(row.getVerifiedByUserId()),
                row.getIndustryCode(),
                "ACTIVE"
        );
    }

    public PageView<StandardJobView> listStandardJobs(String cursorStr, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        Long cursor = parseOptionalLong(cursorStr, "cursor");
        List<CatalogMapper.StandardJobRow> rows = catalogMapper.findStandardJobsPage(cursor, safeLimit + 1);
        boolean hasMore = rows.size() > safeLimit;
        List<CatalogMapper.StandardJobRow> page = hasMore ? rows.subList(0, safeLimit) : rows;
        String nextCursor = hasMore ? String.valueOf(page.get(page.size() - 1).id()) : null;
        List<StandardJobView> items = page.stream()
                .map(j -> new StandardJobView(String.valueOf(j.id()), j.jobName(), j.classificationCode(), j.stateCode()))
                .toList();
        return new PageView<>(items, nextCursor, catalogMapper.countStandardJobs());
    }

    @Transactional
    public StandardJobView createStandardJob(String jobName, String classificationCode) {
        CatalogMapper.NewStandardJobRow row = new CatalogMapper.NewStandardJobRow(
                jobName.trim(), trimOrNull(classificationCode), "ACTIVE");
        catalogMapper.insertStandardJob(row);
        return new StandardJobView(String.valueOf(row.getId()), row.getJobName(), row.getClassificationCode(), "ACTIVE");
    }

    public List<DataSourceView> listDataSources() {
        return catalogMapper.findAllDataSources().stream()
                .map(CatalogService::toDataSourceView)
                .toList();
    }

    @Transactional
    public DataSourceView createDataSource(String sourceKey, String sourceName, String channel,
                                           String originRef, String complianceBasis) {
        if (complianceBasis == null || complianceBasis.isBlank()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "MISSING_COMPLIANCE_BASIS", "登记数据来源必须提供合规授权依据");
        }
        CatalogMapper.NewDataSourceRow row = new CatalogMapper.NewDataSourceRow(
                sourceKey.trim().getBytes(StandardCharsets.UTF_8),
                sourceName.trim(),
                channel.trim(),
                originRef.trim(),
                complianceBasis.trim(),
                "ACTIVE"
        );
        try {
            catalogMapper.insertDataSource(row);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_DATA_SOURCE", "数据源编码已存在: " + sourceKey.trim());
        }
        return toDataSourceView(catalogMapper.findDataSourceById(row.getId()));
    }

    public List<IngestionTaskView> listIngestionTasks() {
        return catalogMapper.findAllIngestionTasks().stream()
                .map(CatalogService::toTaskView)
                .toList();
    }

    @Transactional
    public IngestionTaskView createIngestionTask(String sourceIdStr, String methodCode,
                                                 String scheduleRef, String incrementalCursor, String stateCode) {
        long sourceId = parseRequiredLong(sourceIdStr, "sourceId");
        if (catalogMapper.findDataSourceById(sourceId) == null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "DATA_SOURCE_NOT_FOUND", "绑定的数据来源不存在");
        }
        String method = validateMethod(methodCode);
        String state = validateState(stateCode == null || stateCode.isBlank() ? "ACTIVE" : stateCode);
        CatalogMapper.NewIngestionTaskRow row = new CatalogMapper.NewIngestionTaskRow(
                sourceId, method, trimOrNull(scheduleRef), trimOrNull(incrementalCursor), state);
        catalogMapper.insertIngestionTask(row);
        return toTaskView(catalogMapper.findIngestionTaskById(row.getId()));
    }

    @Transactional
    public IngestionTaskView updateIngestionTask(long taskId, String sourceIdStr, String methodCode,
                                                 String scheduleRef, String incrementalCursor, String stateCode) {
        CatalogMapper.IngestionTaskRow existing = catalogMapper.findIngestionTaskById(taskId);
        if (existing == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "INGESTION_TASK_NOT_FOUND", "采集任务不存在");
        }
        long sourceId = (sourceIdStr == null || sourceIdStr.isBlank()) ? existing.sourceId() : parseRequiredLong(sourceIdStr, "sourceId");
        if (catalogMapper.findDataSourceById(sourceId) == null) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "DATA_SOURCE_NOT_FOUND", "绑定的数据来源不存在");
        }
        String method = (methodCode == null || methodCode.isBlank()) ? existing.methodCode() : validateMethod(methodCode);
        String state = (stateCode == null || stateCode.isBlank()) ? existing.stateCode() : validateState(stateCode);
        String schedule = scheduleRef != null ? trimOrNull(scheduleRef) : existing.scheduleRef();
        String cursor = incrementalCursor != null ? trimOrNull(incrementalCursor) : existing.incrementalCursor();

        catalogMapper.updateIngestionTask(taskId, sourceId, method, schedule, cursor, state);
        return toTaskView(catalogMapper.findIngestionTaskById(taskId));
    }

    private CatalogMapper.RegionRow resolveParentProvince(String parentIdStr, String parentCode) {
        if (parentIdStr != null && !parentIdStr.isBlank()) {
            return catalogMapper.findRegionById(parseRequiredLong(parentIdStr, "parentId"));
        }
        if (parentCode != null && !parentCode.isBlank()) {
            return catalogMapper.findRegionByCode(parentCode.trim().getBytes(StandardCharsets.UTF_8));
        }
        return null;
    }

    private static String validateMethod(String methodCode) {
        String upper = methodCode.trim().toUpperCase();
        if (!ALLOWED_METHODS.contains(upper)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_METHOD_CODE", "不支持的采集方式: " + methodCode);
        }
        return upper;
    }

    private static String validateState(String stateCode) {
        String upper = stateCode.trim().toUpperCase();
        if (!ALLOWED_STATES.contains(upper)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATE_CODE", "不支持的状态编码: " + stateCode);
        }
        return upper;
    }

    private static DataSourceView toDataSourceView(CatalogMapper.DataSourceRow r) {
        return new DataSourceView(String.valueOf(r.id()), r.sourceKey(), r.sourceName(), r.channel(),
                r.originRef(), r.complianceBasis(), r.stateCode());
    }

    private static IngestionTaskView toTaskView(CatalogMapper.IngestionTaskRow t) {
        return new IngestionTaskView(String.valueOf(t.id()), String.valueOf(t.sourceId()), t.methodCode(),
                t.scheduleRef(), t.incrementalCursor(), t.stateCode());
    }

    private static long parseRequiredLong(String raw, String field) {
        try {
            return Long.parseLong(raw.trim());
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", field + " 格式无效");
        }
    }

    private static Long parseOptionalLong(String raw, String field) {
        return (raw == null || raw.isBlank()) ? null : parseRequiredLong(raw, field);
    }

    private static String trimOrNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    public record RegionView(String regionId, String parentId, String regionCode, String regionName, String regionLevel) {}
    public record EnterpriseView(String enterpriseId, String enterpriseName, String identityType, String identityValue,
                                 String identityBasis, String verifiedByUserId, String industryCode, String stateCode) {}
    public record StandardJobView(String standardJobId, String jobName, String classificationCode, String stateCode) {}
    public record DataSourceView(String sourceId, String sourceKey, String sourceName, String channel,
                                 String originRef, String complianceBasis, String stateCode) {}
    public record IngestionTaskView(String taskId, String sourceId, String methodCode, String scheduleRef,
                                    String incrementalCursor, String stateCode) {}
}
