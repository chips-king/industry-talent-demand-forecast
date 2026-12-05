package io.github.chipsking.talentforecast.data.infrastructure.persistence;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface ReportMapper {

    @Insert("""
            INSERT INTO analysis_report (
                forecast_run_id, author_id, report_kind, report_year, title,
                basis, report_content, state_code, failure_reason
            ) VALUES (
                #{row.forecastRunId}, #{row.authorId}, #{row.reportKind}, #{row.reportYear}, #{row.title},
                #{row.basisJson}, #{row.reportContent}, #{row.stateCode}, #{row.failureReason}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertReport(@Param("row") NewReportRow row);

    @Select("""
            SELECT id,
                   forecast_run_id AS forecastRunId,
                   author_id AS authorId,
                   report_kind AS reportKind,
                   report_year AS reportYear,
                   title,
                   CAST(basis AS CHAR CHARACTER SET utf8mb4) AS basisJson,
                   report_content AS reportContent,
                   state_code AS stateCode,
                   failure_reason AS failureReason
            FROM analysis_report
            WHERE id = #{reportId}
            LIMIT 1
            """)
    ReportRow findReportById(@Param("reportId") long reportId);

    @Select("""
            <script>
            SELECT id,
                   forecast_run_id AS forecastRunId,
                   author_id AS authorId,
                   report_kind AS reportKind,
                   report_year AS reportYear,
                   title,
                   CAST(basis AS CHAR CHARACTER SET utf8mb4) AS basisJson,
                   report_content AS reportContent,
                   state_code AS stateCode,
                   failure_reason AS failureReason
            FROM analysis_report
            <where>
                <if test="reportKind != null and reportKind != ''"> AND report_kind = #{reportKind} </if>
                <if test="reportYear != null"> AND report_year = #{reportYear} </if>
                <if test="cursor != null"> AND id &lt; #{cursor} </if>
            </where>
            ORDER BY id DESC
            LIMIT #{limitPlusOne}
            </script>
            """)
    List<ReportRow> queryReports(@Param("reportKind") String reportKind,
                                 @Param("reportYear") Integer reportYear,
                                 @Param("cursor") Long cursor,
                                 @Param("limitPlusOne") int limitPlusOne);

    @Select("""
            <script>
            SELECT COUNT(*) FROM analysis_report
            <where>
                <if test="reportKind != null and reportKind != ''"> AND report_kind = #{reportKind} </if>
                <if test="reportYear != null"> AND report_year = #{reportYear} </if>
            </where>
            </script>
            """)
    long countReports(@Param("reportKind") String reportKind, @Param("reportYear") Integer reportYear);

    @Update("UPDATE analysis_report SET state_code = 'RUNNING' WHERE id = #{reportId} AND state_code = 'QUEUED'")
    int claimQueuedReport(@Param("reportId") long reportId);

    @Update("UPDATE analysis_report SET state_code = 'QUEUED' WHERE id = #{reportId} AND state_code = 'RUNNING'")
    int rollbackReportToQueued(@Param("reportId") long reportId);

    @Update("""
            UPDATE analysis_report
            SET state_code = 'SUCCEEDED',
                report_content = #{reportContent},
                failure_reason = NULL
            WHERE id = #{reportId} AND state_code = 'RUNNING'
            """)
    int completeReportSucceeded(@Param("reportId") long reportId, @Param("reportContent") String reportContent);

    @Update("""
            UPDATE analysis_report
            SET state_code = 'FAILED',
                failure_reason = #{failureReason}
            WHERE id = #{reportId} AND state_code = 'RUNNING'
            """)
    int completeReportFailed(@Param("reportId") long reportId, @Param("failureReason") String failureReason);

    record ReportRow(long id, Long forecastRunId, long authorId, String reportKind, Integer reportYear,
                     String title, String basisJson, String reportContent, String stateCode, String failureReason) {}

    class NewReportRow {
        private Long id;
        private final Long forecastRunId;
        private final long authorId;
        private final String reportKind;
        private final Integer reportYear;
        private final String title;
        private final String basisJson;
        private final String reportContent;
        private final String stateCode;
        private final String failureReason;

        public NewReportRow(Long forecastRunId, long authorId, String reportKind, Integer reportYear,
                            String title, String basisJson, String reportContent, String stateCode, String failureReason) {
            this.forecastRunId = forecastRunId;
            this.authorId = authorId;
            this.reportKind = reportKind;
            this.reportYear = reportYear;
            this.title = title;
            this.basisJson = basisJson;
            this.reportContent = reportContent;
            this.stateCode = stateCode;
            this.failureReason = failureReason;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getForecastRunId() { return forecastRunId; }
        public long getAuthorId() { return authorId; }
        public String getReportKind() { return reportKind; }
        public Integer getReportYear() { return reportYear; }
        public String getTitle() { return title; }
        public String getBasisJson() { return basisJson; }
        public String getReportContent() { return reportContent; }
        public String getStateCode() { return stateCode; }
        public String getFailureReason() { return failureReason; }
    }
}
