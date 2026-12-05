package io.github.chipsking.talentforecast.data.infrastructure.persistence;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ForecastMapper {

    @Select("""
            <script>
            SELECT rp.standard_job_id AS dimId,
                   COALESCE(sj.job_name, '软件与信息技术服务业总计') AS dimLabel,
                   DATE_FORMAT(rp.published_date, '%Y-%m') AS monthKey,
                   COUNT(DISTINCT rp.id) AS obsCount
            FROM recruitment_posting rp
            LEFT JOIN standard_job sj ON rp.standard_job_id = sj.id
            WHERE rp.record_state = 'ACTIVE'
              AND rp.merged_into_id IS NULL
              AND rp.published_date IS NOT NULL
              <if test="standardJobId != null"> AND rp.standard_job_id = #{standardJobId} </if>
              <if test="regionId != null">
                AND EXISTS (
                  SELECT 1 FROM posting_region pr JOIN region r ON pr.region_id = r.id
                  WHERE pr.posting_id = rp.id AND (r.id = #{regionId} OR r.parent_id = #{regionId})
                )
              </if>
              <if test="dateFrom != null"> AND rp.published_date &gt;= #{dateFrom} </if>
              <if test="dateTo != null"> AND rp.published_date &lt;= #{dateTo} </if>
            GROUP BY rp.standard_job_id, sj.job_name, monthKey
            ORDER BY rp.standard_job_id ASC, monthKey ASC
            </script>
            """)
    List<MonthlyDimCountRow> queryMonthlyJobCounts(@Param("standardJobId") Long standardJobId,
                                                   @Param("regionId") Long regionId,
                                                   @Param("dateFrom") LocalDate dateFrom,
                                                   @Param("dateTo") LocalDate dateTo);

    @Select("""
            <script>
            SELECT ps.skill_id AS dimId,
                   st.skill_name AS dimLabel,
                   DATE_FORMAT(rp.published_date, '%Y-%m') AS monthKey,
                   COUNT(DISTINCT rp.id) AS obsCount
            FROM recruitment_posting rp
            JOIN posting_skill ps ON ps.posting_id = rp.id
            JOIN skill_tag st ON st.id = ps.skill_id
            WHERE rp.record_state = 'ACTIVE'
              AND rp.merged_into_id IS NULL
              AND rp.published_date IS NOT NULL
              AND ps.state_code IN ('AUTO_MATCHED', 'MANUAL_CONFIRMED')
              AND st.state_code = 'ACTIVE'
              <if test="standardJobId != null"> AND rp.standard_job_id = #{standardJobId} </if>
              <if test="regionId != null">
                AND EXISTS (
                  SELECT 1 FROM posting_region pr JOIN region r ON pr.region_id = r.id
                  WHERE pr.posting_id = rp.id AND (r.id = #{regionId} OR r.parent_id = #{regionId})
                )
              </if>
              <if test="dateFrom != null"> AND rp.published_date &gt;= #{dateFrom} </if>
              <if test="dateTo != null"> AND rp.published_date &lt;= #{dateTo} </if>
            GROUP BY ps.skill_id, st.skill_name, monthKey
            ORDER BY ps.skill_id ASC, monthKey ASC
            </script>
            """)
    List<MonthlyDimCountRow> queryMonthlySkillCounts(@Param("standardJobId") Long standardJobId,
                                                     @Param("regionId") Long regionId,
                                                     @Param("dateFrom") LocalDate dateFrom,
                                                     @Param("dateTo") LocalDate dateTo);

    @Select("""
            <script>
            SELECT COALESCE(r.parent_id, r.id) AS dimId,
                   COALESCE(parent.region_name, r.region_name) AS dimLabel,
                   DATE_FORMAT(rp.published_date, '%Y-%m') AS monthKey,
                   COUNT(DISTINCT rp.id) AS obsCount
            FROM recruitment_posting rp
            JOIN posting_region pr ON pr.posting_id = rp.id
            JOIN region r ON r.id = pr.region_id
            LEFT JOIN region parent ON parent.id = r.parent_id
            WHERE rp.record_state = 'ACTIVE'
              AND rp.merged_into_id IS NULL
              AND rp.published_date IS NOT NULL
              <if test="standardJobId != null"> AND rp.standard_job_id = #{standardJobId} </if>
              <if test="regionId != null"> AND (r.id = #{regionId} OR r.parent_id = #{regionId}) </if>
              <if test="dateFrom != null"> AND rp.published_date &gt;= #{dateFrom} </if>
              <if test="dateTo != null"> AND rp.published_date &lt;= #{dateTo} </if>
            GROUP BY COALESCE(r.parent_id, r.id), COALESCE(parent.region_name, r.region_name), monthKey
            ORDER BY dimId ASC, monthKey ASC
            </script>
            """)
    List<MonthlyDimCountRow> queryMonthlyRegionCounts(@Param("standardJobId") Long standardJobId,
                                                      @Param("regionId") Long regionId,
                                                      @Param("dateFrom") LocalDate dateFrom,
                                                      @Param("dateTo") LocalDate dateTo);

    @Select("""
            <script>
            SELECT DATE_FORMAT(rp.published_date, '%Y-%m') AS monthKey,
                   COUNT(DISTINCT rp.id) AS obsCount
            FROM recruitment_posting rp
            WHERE rp.record_state = 'ACTIVE'
              AND rp.merged_into_id IS NULL
              AND rp.published_date IS NOT NULL
              <if test="standardJobId != null"> AND rp.standard_job_id = #{standardJobId} </if>
              <if test="regionId != null">
                AND EXISTS (
                  SELECT 1 FROM posting_region pr JOIN region r ON pr.region_id = r.id
                  WHERE pr.posting_id = rp.id AND (r.id = #{regionId} OR r.parent_id = #{regionId})
                )
              </if>
              <if test="dateFrom != null"> AND rp.published_date &gt;= #{dateFrom} </if>
              <if test="dateTo != null"> AND rp.published_date &lt;= #{dateTo} </if>
            GROUP BY monthKey
            ORDER BY monthKey ASC
            </script>
            """)
    List<MonthlyTotalRow> queryMonthlyAggregateCounts(@Param("standardJobId") Long standardJobId,
                                                      @Param("regionId") Long regionId,
                                                      @Param("dateFrom") LocalDate dateFrom,
                                                      @Param("dateTo") LocalDate dateTo);

    @Select("""
            <script>
            SELECT MIN(rp.published_date) AS minDate,
                   MAX(rp.published_date) AS maxDate,
                   COUNT(DISTINCT rp.id) AS totalCount
            FROM recruitment_posting rp
            WHERE rp.record_state = 'ACTIVE'
              AND rp.merged_into_id IS NULL
              AND rp.published_date IS NOT NULL
              <if test="standardJobId != null"> AND rp.standard_job_id = #{standardJobId} </if>
              <if test="regionId != null">
                AND EXISTS (
                  SELECT 1 FROM posting_region pr JOIN region r ON pr.region_id = r.id
                  WHERE pr.posting_id = rp.id AND (r.id = #{regionId} OR r.parent_id = #{regionId})
                )
              </if>
              <if test="dateFrom != null"> AND rp.published_date &gt;= #{dateFrom} </if>
              <if test="dateTo != null"> AND rp.published_date &lt;= #{dateTo} </if>
            </script>
            """)
    DateBoundsRow queryObservedDateBounds(@Param("standardJobId") Long standardJobId,
                                          @Param("regionId") Long regionId,
                                          @Param("dateFrom") LocalDate dateFrom,
                                          @Param("dateTo") LocalDate dateTo);

    @Insert("""
            INSERT INTO forecast_run (
                model_config_version_id, input_scope, state_code, accepted_at, request_id
            ) VALUES (
                #{row.modelConfigVersionId}, #{row.inputScopeJson}, 'QUEUED', #{row.acceptedAt}, #{row.requestIdBytes}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertForecastRun(@Param("row") NewForecastRunRow row);

    @Select("""
            SELECT id,
                   model_config_version_id AS modelConfigVersionId,
                   CAST(input_scope AS CHAR CHARACTER SET utf8mb4) AS inputScopeJson,
                   state_code AS stateCode,
                   accepted_at AS acceptedAt,
                   started_at AS startedAt,
                   finished_at AS finishedAt,
                   result_code AS resultCode,
                   failure_code AS failureCode,
                   failure_reason AS failureReason,
                   CAST(request_id AS CHAR CHARACTER SET utf8mb4) AS requestId
            FROM forecast_run
            WHERE id = #{runId}
            LIMIT 1
            """)
    ForecastRunRow findRunById(@Param("runId") long runId);

    @Update("""
            UPDATE forecast_run
            SET state_code = 'RUNNING',
                started_at = #{claimedStartedAt}
            WHERE id = #{runId}
              AND (state_code = 'QUEUED'
                   OR (state_code = 'RUNNING' AND started_at < NOW(6) - INTERVAL 15 MINUTE))
            """)
    int claimRunForExecution(@Param("runId") long runId, @Param("claimedStartedAt") LocalDateTime claimedStartedAt);

    @Update("""
            UPDATE forecast_run
            SET state_code = 'SUCCEEDED',
                finished_at = #{finishedAt},
                result_code = 'COMPLETED',
                failure_code = NULL,
                failure_reason = NULL
            WHERE id = #{runId}
              AND state_code = 'RUNNING'
              AND started_at = #{claimedStartedAt}
            """)
    int completeRunSucceeded(@Param("runId") long runId,
                             @Param("claimedStartedAt") LocalDateTime claimedStartedAt,
                             @Param("finishedAt") LocalDateTime finishedAt);

    @Update("""
            UPDATE forecast_run
            SET state_code = 'FAILED',
                finished_at = #{finishedAt},
                result_code = 'FAILED',
                failure_code = #{failureCode},
                failure_reason = #{failureReason}
            WHERE id = #{runId}
              AND state_code = 'RUNNING'
              AND started_at = #{claimedStartedAt}
            """)
    int completeRunFailed(@Param("runId") long runId,
                          @Param("claimedStartedAt") LocalDateTime claimedStartedAt,
                          @Param("failureCode") String failureCode,
                          @Param("failureReason") String failureReason,
                          @Param("finishedAt") LocalDateTime finishedAt);

    @Update("""
            UPDATE forecast_run
            SET state_code = 'QUEUED',
                started_at = NULL
            WHERE id = #{runId}
              AND state_code = 'RUNNING'
              AND started_at = #{claimedStartedAt}
            """)
    int rollbackRunToQueued(@Param("runId") long runId, @Param("claimedStartedAt") LocalDateTime claimedStartedAt);

    @Insert("""
            INSERT INTO forecast_result (
                forecast_run_id, standard_job_id, skill_id, region_id, dimension_key,
                period_start, period_end, metric_code, metric_value, rank_no, alert_code, alert_basis
            ) VALUES (
                #{row.forecastRunId}, #{row.standardJobId}, #{row.skillId}, #{row.regionId}, #{row.dimensionKey},
                #{row.periodStart}, #{row.periodEnd}, #{row.metricCode}, #{row.metricValue}, #{row.rankNo},
                #{row.alertCode}, #{row.alertBasisJson}
            ) ON DUPLICATE KEY UPDATE
                metric_value = VALUES(metric_value),
                rank_no = VALUES(rank_no),
                alert_code = VALUES(alert_code),
                alert_basis = VALUES(alert_basis)
            """)
    int upsertForecastResult(@Param("row") NewForecastResultRow row);

    @Select("""
            <script>
            SELECT fr.id,
                   fr.forecast_run_id AS forecastRunId,
                   fr.standard_job_id AS standardJobId,
                   sj.job_name AS standardJobName,
                   fr.skill_id AS skillId,
                   st.skill_name AS skillName,
                   fr.region_id AS regionId,
                   r.region_name AS regionName,
                   fr.period_start AS periodStart,
                   fr.period_end AS periodEnd,
                   fr.metric_code AS metricCode,
                   fr.metric_value AS metricValue,
                   fr.rank_no AS rankNo,
                   fr.alert_code AS alertCode,
                   CAST(fr.alert_basis AS CHAR CHARACTER SET utf8mb4) AS alertBasisJson
            FROM forecast_result fr
            LEFT JOIN standard_job sj ON fr.standard_job_id = sj.id
            LEFT JOIN skill_tag st ON fr.skill_id = st.id
            LEFT JOIN region r ON fr.region_id = r.id
            WHERE fr.forecast_run_id = #{runId}
              <if test="periodFrom != null"> AND fr.period_start &gt;= #{periodFrom} </if>
              <if test="periodTo != null"> AND fr.period_start &lt;= #{periodTo} </if>
              <if test="cursor != null"> AND fr.id &gt; #{cursor} </if>
            ORDER BY fr.id ASC
            LIMIT #{limitPlusOne}
            </script>
            """)
    List<ForecastResultRow> findResultsByRunIdPaged(@Param("runId") long runId,
                                                    @Param("periodFrom") LocalDate periodFrom,
                                                    @Param("periodTo") LocalDate periodTo,
                                                    @Param("cursor") Long cursor,
                                                    @Param("limitPlusOne") int limitPlusOne);

    @Select("""
            SELECT fr.id,
                   fr.forecast_run_id AS forecastRunId,
                   fr.standard_job_id AS standardJobId,
                   sj.job_name AS standardJobName,
                   fr.skill_id AS skillId,
                   st.skill_name AS skillName,
                   fr.region_id AS regionId,
                   r.region_name AS regionName,
                   fr.period_start AS periodStart,
                   fr.period_end AS periodEnd,
                   fr.metric_code AS metricCode,
                   fr.metric_value AS metricValue,
                   fr.rank_no AS rankNo,
                   fr.alert_code AS alertCode,
                   CAST(fr.alert_basis AS CHAR CHARACTER SET utf8mb4) AS alertBasisJson
            FROM forecast_result fr
            LEFT JOIN standard_job sj ON fr.standard_job_id = sj.id
            LEFT JOIN skill_tag st ON fr.skill_id = st.id
            LEFT JOIN region r ON fr.region_id = r.id
            WHERE fr.forecast_run_id = #{runId}
            ORDER BY fr.period_start ASC, fr.rank_no ASC, fr.id ASC
            """)
    List<ForecastResultRow> findResultsByRunId(@Param("runId") long runId);

    @Insert("""
            INSERT INTO forecast_evaluation (forecast_run_id, metric_code, metric_value, basis, evaluated_at)
            VALUES (#{row.forecastRunId}, #{row.metricCode}, #{row.metricValue}, #{row.basisJson}, #{row.evaluatedAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertEvaluation(@Param("row") NewEvaluationRow row);

    @Select("""
            SELECT id, forecast_run_id AS forecastRunId, metric_code AS metricCode,
                   metric_value AS metricValue, CAST(basis AS CHAR CHARACTER SET utf8mb4) AS basisJson,
                   evaluated_at AS evaluatedAt
            FROM forecast_evaluation
            WHERE forecast_run_id = #{runId}
            ORDER BY id DESC
            """)
    List<ForecastEvaluationRow> findEvaluationsByRunId(@Param("runId") long runId);

    record MonthlyDimCountRow(Long dimId, String dimLabel, String monthKey, long obsCount) {}
    record MonthlyTotalRow(String monthKey, long obsCount) {}
    record DateBoundsRow(LocalDate minDate, LocalDate maxDate, long totalCount) {}

    record ForecastRunRow(long id, long modelConfigVersionId, String inputScopeJson, String stateCode,
                          LocalDateTime acceptedAt, LocalDateTime startedAt, LocalDateTime finishedAt,
                          String resultCode, String failureCode, String failureReason, String requestId) {}

    record ForecastResultRow(long id, long forecastRunId, Long standardJobId, String standardJobName,
                             Long skillId, String skillName, Long regionId, String regionName,
                             LocalDate periodStart, LocalDate periodEnd, String metricCode,
                             BigDecimal metricValue, Integer rankNo, String alertCode, String alertBasisJson) {}

    record ForecastEvaluationRow(long id, long forecastRunId, String metricCode, BigDecimal metricValue,
                                 String basisJson, LocalDateTime evaluatedAt) {}

    class NewForecastRunRow {
        private Long id;
        private final long modelConfigVersionId;
        private final String inputScopeJson;
        private final LocalDateTime acceptedAt;
        private final byte[] requestIdBytes;
        public NewForecastRunRow(long modelConfigVersionId, String inputScopeJson, LocalDateTime acceptedAt, byte[] requestIdBytes) {
            this.modelConfigVersionId = modelConfigVersionId;
            this.inputScopeJson = inputScopeJson;
            this.acceptedAt = acceptedAt;
            this.requestIdBytes = requestIdBytes;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getModelConfigVersionId() { return modelConfigVersionId; }
        public String getInputScopeJson() { return inputScopeJson; }
        public LocalDateTime getAcceptedAt() { return acceptedAt; }
        public byte[] getRequestIdBytes() { return requestIdBytes; }
    }

    class NewForecastResultRow {
        private final long forecastRunId;
        private final Long standardJobId;
        private final Long skillId;
        private final Long regionId;
        private final byte[] dimensionKey;
        private final LocalDate periodStart;
        private final LocalDate periodEnd;
        private final String metricCode;
        private final BigDecimal metricValue;
        private final Integer rankNo;
        private final String alertCode;
        private final String alertBasisJson;

        public NewForecastResultRow(long forecastRunId, Long standardJobId, Long skillId, Long regionId,
                                    byte[] dimensionKey, LocalDate periodStart, LocalDate periodEnd,
                                    String metricCode, BigDecimal metricValue, Integer rankNo,
                                    String alertCode, String alertBasisJson) {
            this.forecastRunId = forecastRunId;
            this.standardJobId = standardJobId;
            this.skillId = skillId;
            this.regionId = regionId;
            this.dimensionKey = dimensionKey;
            this.periodStart = periodStart;
            this.periodEnd = periodEnd;
            this.metricCode = metricCode;
            this.metricValue = metricValue;
            this.rankNo = rankNo;
            this.alertCode = alertCode;
            this.alertBasisJson = alertBasisJson;
        }
        public long getForecastRunId() { return forecastRunId; }
        public Long getStandardJobId() { return standardJobId; }
        public Long getSkillId() { return skillId; }
        public Long getRegionId() { return regionId; }
        public byte[] getDimensionKey() { return dimensionKey; }
        public LocalDate getPeriodStart() { return periodStart; }
        public LocalDate getPeriodEnd() { return periodEnd; }
        public String getMetricCode() { return metricCode; }
        public BigDecimal getMetricValue() { return metricValue; }
        public Integer getRankNo() { return rankNo; }
        public String getAlertCode() { return alertCode; }
        public String getAlertBasisJson() { return alertBasisJson; }
    }

    class NewEvaluationRow {
        private Long id;
        private final long forecastRunId;
        private final String metricCode;
        private final BigDecimal metricValue;
        private final String basisJson;
        private final LocalDateTime evaluatedAt;
        public NewEvaluationRow(long forecastRunId, String metricCode, BigDecimal metricValue, String basisJson, LocalDateTime evaluatedAt) {
            this.forecastRunId = forecastRunId;
            this.metricCode = metricCode;
            this.metricValue = metricValue;
            this.basisJson = basisJson;
            this.evaluatedAt = evaluatedAt;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getForecastRunId() { return forecastRunId; }
        public String getMetricCode() { return metricCode; }
        public BigDecimal getMetricValue() { return metricValue; }
        public String getBasisJson() { return basisJson; }
        public LocalDateTime getEvaluatedAt() { return evaluatedAt; }
    }
}
