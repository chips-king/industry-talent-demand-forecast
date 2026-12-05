package io.github.chipsking.talentforecast.data.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.data.domain.ApiException;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.AnalyticsMapper;
import io.github.chipsking.talentforecast.data.infrastructure.persistence.CatalogMapper;
import io.github.chipsking.talentforecast.data.interfaces.web.PageView;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

// Implements: REQ-03, REQ-04, AC-03
@Service
public class AnalyticsService {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);
    private static final Duration DASHBOARD_TTL = Duration.ofSeconds(60);
    private static final String SCOPE_NOTE = "统计口径：仅包含长三角（苏浙沪皖）软件与信息技术服务业 ACTIVE 且未归并（merged_into_id IS NULL）岗位发布，多地点与多技能关联均按 posting_id 去重计数。";

    private final AnalyticsMapper analyticsMapper;
    private final CatalogMapper catalogMapper;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public AnalyticsService(AnalyticsMapper analyticsMapper,
                            CatalogMapper catalogMapper,
                            StringRedisTemplate redisTemplate,
                            ObjectMapper objectMapper) {
        this.analyticsMapper = analyticsMapper;
        this.catalogMapper = catalogMapper;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    public PageView<PostingView> queryPostings(AnalyticsMapper.FilterParams filter, String cursor, int limit) {
        validateFilter(filter);
        int safeLimit = Math.max(1, Math.min(limit, 100));
        Long cursorId = parseOptionalLong(cursor, "cursor");

        List<AnalyticsMapper.PostingRow> rows = analyticsMapper.queryPostings(filter, cursorId, safeLimit + 1);
        boolean hasMore = rows.size() > safeLimit;
        List<AnalyticsMapper.PostingRow> pageRows = hasMore ? rows.subList(0, safeLimit) : rows;
        long total = analyticsMapper.countPostings(filter);
        String nextCursor = hasMore ? String.valueOf(pageRows.get(pageRows.size() - 1).id()) : null;

        List<PostingView> views = pageRows.stream()
                .map(r -> new PostingView(
                        String.valueOf(r.id()),
                        r.enterpriseName(),
                        r.standardJobId() == null ? null : String.valueOf(r.standardJobId()),
                        r.standardJobName(),
                        r.originalJobName(),
                        analyticsMapper.findPostingRegions(r.id()).stream()
                                .map(AnalyticsMapper.PostingRegionItem::regionName)
                                .toList(),
                        r.publishedDate() == null ? null : r.publishedDate().toString(),
                        r.publishedAt() == null ? null : OffsetDateTime.of(r.publishedAt(), CHINA_OFFSET),
                        r.salaryMin(),
                        r.salaryMax(),
                        r.salaryText(),
                        r.educationCode(),
                        r.educationRequirement(),
                        r.experienceCode(),
                        r.experienceRequirement()
                ))
                .toList();
        return new PageView<>(views, nextCursor, total);
    }

    public PostingAnalyticsView getPostingAnalytics(AnalyticsMapper.FilterParams filter) {
        validateFilter(filter);
        AnalyticsMapper.SummaryStats stats = analyticsMapper.summarizePostings(filter);
        return new PostingAnalyticsView(
                stats.totalCount(),
                scaleMoney(stats.avgSalaryMin()),
                scaleMoney(stats.avgSalaryMax()),
                analyticsMapper.queryMonthlyTrends(filter).stream()
                        .map(t -> new MonthlyTrendItem(t.monthKey(), t.postingCount(),
                                scaleMoney(t.avgSalaryMin()), scaleMoney(t.avgSalaryMax())))
                        .toList(),
                analyticsMapper.queryEducationBreakdown(filter).stream()
                        .map(b -> new BucketCountItem(b.code(), b.postingCount()))
                        .toList(),
                analyticsMapper.querySalaryBrackets(filter).stream()
                        .map(b -> new BucketCountItem(b.code(), b.postingCount()))
                        .toList(),
                SCOPE_NOTE
        );
    }

    public SkillAnalyticsView getSkillAnalytics(AnalyticsMapper.FilterParams filter) {
        validateFilter(filter);
        long taggedPostings = analyticsMapper.countTaggedPostings(filter);
        return new SkillAnalyticsView(
                taggedPostings,
                analyticsMapper.queryTopSkills(filter).stream()
                        .map(s -> new SkillRankItem(String.valueOf(s.skillId()), s.skillName(), s.kindCode(), s.postingCount()))
                        .toList(),
                analyticsMapper.queryMonthlySkillTrends(filter).stream()
                        .map(m -> new SkillMonthTrendItem(m.monthKey(), String.valueOf(m.skillId()), m.skillName(), m.postingCount()))
                        .toList(),
                analyticsMapper.querySkillCoOccurrences(filter).stream()
                        .map(c -> new SkillCoOccurrenceItem(
                                String.valueOf(c.skillIdA()), c.skillNameA(),
                                String.valueOf(c.skillIdB()), c.skillNameB(), c.coCount()))
                        .toList(),
                SCOPE_NOTE
        );
    }

    public DashboardOverviewView getDashboardOverview(AnalyticsMapper.FilterParams filter) {
        validateFilter(filter);
        String cacheKey = buildDashboardCacheKey(filter);
        try {
            String cached = redisTemplate.opsForValue().get(cacheKey);
            if (cached != null && !cached.isBlank()) {
                return objectMapper.readValue(cached, DashboardOverviewView.class);
            }
        } catch (Exception ignored) {
            // Fall through to DB query on cache miss or serialization issue
        }

        AnalyticsMapper.SummaryStats stats = analyticsMapper.summarizePostings(filter);
        DashboardOverviewView overview = new DashboardOverviewView(
                stats.totalCount(),
                scaleMoney(stats.avgSalaryMin()),
                scaleMoney(stats.avgSalaryMax()),
                analyticsMapper.queryProvinceDistribution(filter).stream()
                        .map(r -> new RegionCountItem(String.valueOf(r.regionId()), r.regionName(), r.postingCount()))
                        .toList(),
                analyticsMapper.queryTopJobs(filter).stream()
                        .map(j -> new JobRankItem(String.valueOf(j.standardJobId()), j.jobName(), j.postingCount()))
                        .toList(),
                analyticsMapper.queryTopSkills(filter).stream()
                        .map(s -> new SkillRankItem(String.valueOf(s.skillId()), s.skillName(), s.kindCode(), s.postingCount()))
                        .toList(),
                analyticsMapper.queryMonthlyTrends(filter).stream()
                        .map(t -> new MonthlyTrendItem(t.monthKey(), t.postingCount(),
                                scaleMoney(t.avgSalaryMin()), scaleMoney(t.avgSalaryMax())))
                        .toList(),
                analyticsMapper.queryEducationBreakdown(filter).stream()
                        .map(b -> new BucketCountItem(b.code(), b.postingCount()))
                        .toList(),
                analyticsMapper.querySalaryBrackets(filter).stream()
                        .map(b -> new BucketCountItem(b.code(), b.postingCount()))
                        .toList(),
                SCOPE_NOTE
        );

        try {
            redisTemplate.opsForValue().set(cacheKey, objectMapper.writeValueAsString(overview), DASHBOARD_TTL);
        } catch (Exception ignored) {
        }
        return overview;
    }

    private void validateFilter(AnalyticsMapper.FilterParams f) {
        if (f.dateFrom() != null && f.dateTo() != null && f.dateFrom().isAfter(f.dateTo())) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_DATE_RANGE", "dateFrom 不能晚于 dateTo");
        }
        CatalogMapper.RegionRow prov = null;
        if (f.provinceId() != null) {
            prov = catalogMapper.findRegionById(f.provinceId());
            if (prov == null || !"PROVINCE".equals(prov.regionLevel())) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "OUT_OF_SCOPE_REGION",
                        "省级行政区不在首期长三角范围内: " + f.provinceId());
            }
        }
        if (f.cityId() != null) {
            CatalogMapper.RegionRow city = catalogMapper.findRegionById(f.cityId());
            if (city == null || !"CITY".equals(city.regionLevel())) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "OUT_OF_SCOPE_REGION",
                        "城市不在首期长三角范围内: " + f.cityId());
            }
            if (prov != null && !Long.valueOf(prov.id()).equals(city.parentId())) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "REGION_HIERARCHY_MISMATCH",
                        "所选城市不属于指定省份");
            }
        }
    }

    private String buildDashboardCacheKey(AnalyticsMapper.FilterParams f) {
        String ver = "0";
        try {
            String v = redisTemplate.opsForValue().get(SkillExtractionService.DASHBOARD_CACHE_VERSION_KEY);
            if (v != null && !v.isBlank()) {
                ver = v;
            }
        } catch (Exception ignored) {
        }
        return "dashboard:overview:v" + ver + ":" + f.provinceId() + ":" + f.cityId() + ":"
                + f.enterpriseId() + ":" + f.standardJobId() + ":" + f.skillId() + ":"
                + f.dateFrom() + ":" + f.dateTo();
    }

    private static BigDecimal scaleMoney(BigDecimal val) {
        return val == null ? null : val.setScale(2, RoundingMode.HALF_UP);
    }

    private static Long parseOptionalLong(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", field + " 格式无效");
        }
    }

    public record PostingView(
            String postingId,
            String enterpriseName,
            String standardJobId,
            String standardJobName,
            String originalJobName,
            List<String> regions,
            String publishedDate,
            OffsetDateTime publishedAt,
            Integer salaryMin,
            Integer salaryMax,
            String salaryText,
            String educationCode,
            String educationRequirement,
            String experienceCode,
            String experienceRequirement
    ) {}

    public record MonthlyTrendItem(String month, long postingCount, BigDecimal avgSalaryMin, BigDecimal avgSalaryMax) {}
    public record BucketCountItem(String code, long postingCount) {}
    public record RegionCountItem(String regionId, String regionName, long postingCount) {}
    public record JobRankItem(String standardJobId, String jobName, long postingCount) {}
    public record SkillRankItem(String skillId, String skillName, String kindCode, long postingCount) {}
    public record SkillMonthTrendItem(String month, String skillId, String skillName, long postingCount) {}
    public record SkillCoOccurrenceItem(String skillIdA, String skillNameA, String skillIdB, String skillNameB, long coCount) {}

    public record PostingAnalyticsView(
            long totalPostings,
            BigDecimal avgSalaryMin,
            BigDecimal avgSalaryMax,
            List<MonthlyTrendItem> monthlyTrends,
            List<BucketCountItem> educationBreakdown,
            List<BucketCountItem> salaryBrackets,
            String scopeNote
    ) {}

    public record SkillAnalyticsView(
            long totalTaggedPostings,
            List<SkillRankItem> topSkills,
            List<SkillMonthTrendItem> monthlySkillTrends,
            List<SkillCoOccurrenceItem> coOccurrences,
            String scopeNote
    ) {}

    public record DashboardOverviewView(
            long totalPostings,
            BigDecimal avgSalaryMin,
            BigDecimal avgSalaryMax,
            List<RegionCountItem> regionDistribution,
            List<JobRankItem> topJobs,
            List<SkillRankItem> topSkills,
            List<MonthlyTrendItem> monthlyTrends,
            List<BucketCountItem> educationBreakdown,
            List<BucketCountItem> salaryBrackets,
            String scopeNote
    ) {}
}
