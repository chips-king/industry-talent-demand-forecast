package io.github.chipsking.talentforecast.data.infrastructure.persistence;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AnalyticsMapper {

    String ACTIVE_FILTER = """
            rp.record_state = 'ACTIVE'
            AND rp.merged_into_id IS NULL
            <if test="f.provinceId != null">
              AND EXISTS (
                SELECT 1 FROM posting_region pr
                JOIN region r ON pr.region_id = r.id
                WHERE pr.posting_id = rp.id AND (r.id = #{f.provinceId} OR r.parent_id = #{f.provinceId})
              )
            </if>
            <if test="f.cityId != null">
              AND EXISTS (
                SELECT 1 FROM posting_region pr
                WHERE pr.posting_id = rp.id AND pr.region_id = #{f.cityId}
              )
            </if>
            <if test="f.enterpriseId != null">
              AND rp.enterprise_id = #{f.enterpriseId}
            </if>
            <if test="f.standardJobId != null">
              AND rp.standard_job_id = #{f.standardJobId}
            </if>
            <if test="f.skillId != null">
              AND EXISTS (
                SELECT 1 FROM posting_skill ps
                WHERE ps.posting_id = rp.id AND ps.skill_id = #{f.skillId} AND ps.state_code &lt;&gt; 'MANUAL_REJECTED'
              )
            </if>
            <if test="f.dateFrom != null">
              AND rp.published_date &gt;= #{f.dateFrom}
            </if>
            <if test="f.dateTo != null">
              AND rp.published_date &lt;= #{f.dateTo}
            </if>
            """;

    @Select("<script>SELECT rp.id, e.enterprise_name AS enterpriseName, rp.standard_job_id AS standardJobId, " +
            "sj.job_name AS standardJobName, rp.original_job_name AS originalJobName, " +
            "rp.education_requirement AS educationRequirement, rp.experience_requirement AS experienceRequirement, " +
            "rp.salary_text AS salaryText, rp.salary_min AS salaryMin, rp.salary_max AS salaryMax, " +
            "rp.education_code AS educationCode, rp.experience_code AS experienceCode, " +
            "rp.published_date AS publishedDate, rp.published_at AS publishedAt " +
            "FROM recruitment_posting rp " +
            "LEFT JOIN enterprise e ON rp.enterprise_id = e.id " +
            "LEFT JOIN standard_job sj ON rp.standard_job_id = sj.id " +
            "<where>" + ACTIVE_FILTER +
            "<if test='cursor != null'> AND rp.id &lt; #{cursor} </if>" +
            "</where> ORDER BY rp.id DESC LIMIT #{limitPlusOne}</script>")
    List<PostingRow> queryPostings(@Param("f") FilterParams f,
                                   @Param("cursor") Long cursor,
                                   @Param("limitPlusOne") int limitPlusOne);

    @Select("<script>SELECT COUNT(*) FROM recruitment_posting rp <where>" + ACTIVE_FILTER + "</where></script>")
    long countPostings(@Param("f") FilterParams f);

    @Select("<script>SELECT COUNT(*) AS totalCount, AVG(rp.salary_min) AS avgSalaryMin, AVG(rp.salary_max) AS avgSalaryMax " +
            "FROM recruitment_posting rp <where>" + ACTIVE_FILTER + "</where></script>")
    SummaryStats summarizePostings(@Param("f") FilterParams f);

    @Select("<script>SELECT DATE_FORMAT(rp.published_date, '%Y-%m') AS monthKey, COUNT(*) AS postingCount, " +
            "AVG(rp.salary_min) AS avgSalaryMin, AVG(rp.salary_max) AS avgSalaryMax " +
            "FROM recruitment_posting rp <where>" + ACTIVE_FILTER +
            " AND rp.published_date IS NOT NULL </where> " +
            "GROUP BY monthKey ORDER BY monthKey ASC</script>")
    List<MonthlyTrendRow> queryMonthlyTrends(@Param("f") FilterParams f);

    @Select("<script>SELECT COALESCE(rp.education_code, 'UNKNOWN') AS code, COUNT(*) AS postingCount " +
            "FROM recruitment_posting rp <where>" + ACTIVE_FILTER + "</where> " +
            "GROUP BY code ORDER BY postingCount DESC</script>")
    List<BucketCountRow> queryEducationBreakdown(@Param("f") FilterParams f);

    @Select("<script>SELECT " +
            "CASE WHEN rp.salary_min IS NULL AND rp.salary_max IS NULL THEN 'MISSING' " +
            "WHEN COALESCE(rp.salary_max, rp.salary_min) &lt; 8000 THEN 'LT_8K' " +
            "WHEN COALESCE(rp.salary_max, rp.salary_min) &lt;= 15000 THEN '8K_15K' " +
            "WHEN COALESCE(rp.salary_max, rp.salary_min) &lt;= 25000 THEN '15K_25K' " +
            "ELSE 'GT_25K' END AS code, COUNT(*) AS postingCount " +
            "FROM recruitment_posting rp <where>" + ACTIVE_FILTER + "</where> " +
            "GROUP BY code ORDER BY postingCount DESC</script>")
    List<BucketCountRow> querySalaryBrackets(@Param("f") FilterParams f);

    @Select("<script>SELECT prov.id AS regionId, prov.region_name AS regionName, COUNT(DISTINCT rp.id) AS postingCount " +
            "FROM recruitment_posting rp " +
            "JOIN posting_region pr ON pr.posting_id = rp.id " +
            "JOIN region r ON pr.region_id = r.id " +
            "JOIN region prov ON prov.id = COALESCE(r.parent_id, r.id) " +
            "<where>" + ACTIVE_FILTER + "</where> " +
            "GROUP BY prov.id, prov.region_name ORDER BY postingCount DESC, prov.id ASC</script>")
    List<RegionCountRow> queryProvinceDistribution(@Param("f") FilterParams f);

    @Select("<script>SELECT sj.id AS standardJobId, sj.job_name AS jobName, COUNT(*) AS postingCount " +
            "FROM recruitment_posting rp " +
            "JOIN standard_job sj ON rp.standard_job_id = sj.id " +
            "<where>" + ACTIVE_FILTER + "</where> " +
            "GROUP BY sj.id, sj.job_name ORDER BY postingCount DESC, sj.id ASC LIMIT 10</script>")
    List<JobRankRow> queryTopJobs(@Param("f") FilterParams f);

    @Select("<script>SELECT COUNT(DISTINCT rp.id) FROM recruitment_posting rp " +
            "JOIN posting_skill ps ON ps.posting_id = rp.id AND ps.state_code &lt;&gt; 'MANUAL_REJECTED' " +
            "<where>" + ACTIVE_FILTER + "</where></script>")
    long countTaggedPostings(@Param("f") FilterParams f);

    @Select("<script>SELECT st.id AS skillId, st.skill_name AS skillName, st.kind_code AS kindCode, " +
            "COUNT(DISTINCT rp.id) AS postingCount " +
            "FROM recruitment_posting rp " +
            "JOIN posting_skill ps ON ps.posting_id = rp.id AND ps.state_code &lt;&gt; 'MANUAL_REJECTED' " +
            "JOIN skill_tag st ON ps.skill_id = st.id " +
            "<where>" + ACTIVE_FILTER + "</where> " +
            "GROUP BY st.id, st.skill_name, st.kind_code ORDER BY postingCount DESC, st.id ASC LIMIT 15</script>")
    List<SkillRankRow> queryTopSkills(@Param("f") FilterParams f);

    @Select("<script>SELECT DATE_FORMAT(rp.published_date, '%Y-%m') AS monthKey, st.id AS skillId, " +
            "st.skill_name AS skillName, COUNT(DISTINCT rp.id) AS postingCount " +
            "FROM recruitment_posting rp " +
            "JOIN posting_skill ps ON ps.posting_id = rp.id AND ps.state_code &lt;&gt; 'MANUAL_REJECTED' " +
            "JOIN skill_tag st ON ps.skill_id = st.id " +
            "<where>" + ACTIVE_FILTER + " AND rp.published_date IS NOT NULL </where> " +
            "GROUP BY monthKey, st.id, st.skill_name ORDER BY monthKey ASC, postingCount DESC</script>")
    List<SkillMonthTrendRow> queryMonthlySkillTrends(@Param("f") FilterParams f);

    @Select("<script>SELECT ps1.skill_id AS skillIdA, st1.skill_name AS skillNameA, " +
            "ps2.skill_id AS skillIdB, st2.skill_name AS skillNameB, COUNT(DISTINCT rp.id) AS coCount " +
            "FROM recruitment_posting rp " +
            "JOIN posting_skill ps1 ON ps1.posting_id = rp.id AND ps1.state_code &lt;&gt; 'MANUAL_REJECTED' " +
            "JOIN posting_skill ps2 ON ps2.posting_id = rp.id AND ps2.state_code &lt;&gt; 'MANUAL_REJECTED' AND ps1.skill_id &lt; ps2.skill_id " +
            "JOIN skill_tag st1 ON ps1.skill_id = st1.id " +
            "JOIN skill_tag st2 ON ps2.skill_id = st2.id " +
            "<where>" + ACTIVE_FILTER + "</where> " +
            "GROUP BY ps1.skill_id, st1.skill_name, ps2.skill_id, st2.skill_name " +
            "ORDER BY coCount DESC, ps1.skill_id ASC, ps2.skill_id ASC LIMIT 20</script>")
    List<SkillCoOccurrenceRow> querySkillCoOccurrences(@Param("f") FilterParams f);

    @Select("""
            SELECT r.id AS regionId, r.region_name AS regionName, r.region_level AS regionLevel
            FROM posting_region pr
            JOIN region r ON pr.region_id = r.id
            WHERE pr.posting_id = #{postingId}
            ORDER BY r.id ASC
            """)
    List<PostingRegionItem> findPostingRegions(@Param("postingId") long postingId);

    record FilterParams(Long provinceId, Long cityId, Long enterpriseId, Long standardJobId,
                        Long skillId, LocalDate dateFrom, LocalDate dateTo) {}

    record PostingRow(long id, String enterpriseName, Long standardJobId, String standardJobName,
                      String originalJobName, String educationRequirement, String experienceRequirement,
                      String salaryText, Integer salaryMin, Integer salaryMax, String educationCode,
                      String experienceCode, LocalDate publishedDate, LocalDateTime publishedAt) {}

    record SummaryStats(long totalCount, BigDecimal avgSalaryMin, BigDecimal avgSalaryMax) {}
    record MonthlyTrendRow(String monthKey, long postingCount, BigDecimal avgSalaryMin, BigDecimal avgSalaryMax) {}
    record BucketCountRow(String code, long postingCount) {}
    record RegionCountRow(long regionId, String regionName, long postingCount) {}
    record JobRankRow(long standardJobId, String jobName, long postingCount) {}
    record SkillRankRow(long skillId, String skillName, String kindCode, long postingCount) {}
    record SkillMonthTrendRow(String monthKey, long skillId, String skillName, long postingCount) {}
    record SkillCoOccurrenceRow(long skillIdA, String skillNameA, long skillIdB, String skillNameB, long coCount) {}
    record PostingRegionItem(long regionId, String regionName, String regionLevel) {}
}
