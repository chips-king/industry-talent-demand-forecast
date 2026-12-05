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
public interface IngestionMapper {

    @Insert("""
            INSERT INTO ingestion_batch (task_id, input_ref, state_code, accepted_at, total_rows, processed_rows, failed_rows, request_id)
            VALUES (#{row.taskId}, #{row.inputRef}, 'QUEUED', #{row.acceptedAt}, 0, 0, 0, #{row.requestIdBytes})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertBatch(@Param("row") NewBatchRow row);

    @Select("""
            SELECT id,
                   task_id AS taskId,
                   input_ref AS inputRef,
                   state_code AS stateCode,
                   accepted_at AS acceptedAt,
                   started_at AS startedAt,
                   finished_at AS finishedAt,
                   result_code AS resultCode,
                   total_rows AS totalRows,
                   processed_rows AS processedRows,
                   failed_rows AS failedRows,
                   failure_code AS failureCode,
                   failure_reason AS failureReason,
                   CAST(request_id AS CHAR CHARACTER SET utf8mb4) AS requestId
            FROM ingestion_batch
            WHERE id = #{batchId}
            LIMIT 1
            """)
    BatchRow findBatchById(@Param("batchId") long batchId);

    @Update("""
            UPDATE ingestion_batch
            SET state_code = 'RUNNING',
                started_at = #{claimedStartedAt}
            WHERE id = #{batchId}
              AND (state_code = 'QUEUED'
                   OR (state_code = 'RUNNING' AND started_at < NOW(6) - INTERVAL 15 MINUTE))
            """)
    int claimBatchForExecution(@Param("batchId") long batchId, @Param("claimedStartedAt") LocalDateTime claimedStartedAt);

    @Update("""
            UPDATE ingestion_batch
            SET total_rows = #{totalRows},
                processed_rows = #{processedRows},
                failed_rows = #{failedRows}
            WHERE id = #{batchId}
              AND state_code = 'RUNNING'
              AND started_at = #{claimedStartedAt}
            """)
    int updateBatchProgress(@Param("batchId") long batchId,
                            @Param("claimedStartedAt") LocalDateTime claimedStartedAt,
                            @Param("totalRows") int totalRows,
                            @Param("processedRows") int processedRows,
                            @Param("failedRows") int failedRows);

    @Update("""
            UPDATE ingestion_batch
            SET state_code = 'SUCCEEDED',
                finished_at = #{finishedAt},
                result_code = 'COMPLETED',
                total_rows = #{totalRows},
                processed_rows = #{processedRows},
                failed_rows = #{failedRows},
                failure_code = NULL,
                failure_reason = NULL
            WHERE id = #{batchId}
              AND state_code = 'RUNNING'
              AND started_at = #{claimedStartedAt}
            """)
    int completeBatchSucceeded(@Param("batchId") long batchId,
                               @Param("claimedStartedAt") LocalDateTime claimedStartedAt,
                               @Param("finishedAt") LocalDateTime finishedAt,
                               @Param("totalRows") int totalRows,
                               @Param("processedRows") int processedRows,
                               @Param("failedRows") int failedRows);

    @Update("""
            UPDATE ingestion_batch
            SET state_code = 'FAILED',
                finished_at = #{finishedAt},
                result_code = 'FAILED',
                failure_code = #{failureCode},
                failure_reason = #{failureReason},
                total_rows = #{totalRows},
                processed_rows = #{processedRows},
                failed_rows = #{failedRows}
            WHERE id = #{batchId}
              AND state_code = 'RUNNING'
              AND started_at = #{claimedStartedAt}
            """)
    int completeBatchFailed(@Param("batchId") long batchId,
                            @Param("claimedStartedAt") LocalDateTime claimedStartedAt,
                            @Param("failureCode") String failureCode,
                            @Param("failureReason") String failureReason,
                            @Param("finishedAt") LocalDateTime finishedAt,
                            @Param("totalRows") int totalRows,
                            @Param("processedRows") int processedRows,
                            @Param("failedRows") int failedRows);

    @Update("""
            UPDATE ingestion_batch
            SET state_code = 'QUEUED',
                started_at = NULL
            WHERE id = #{batchId}
              AND state_code = 'RUNNING'
              AND started_at = #{claimedStartedAt}
            """)
    int rollbackBatchToQueued(@Param("batchId") long batchId, @Param("claimedStartedAt") LocalDateTime claimedStartedAt);

    @Insert("""
            INSERT IGNORE INTO source_record (source_id, batch_id, collected_at, origin_ref, source_identity, content_hash, raw_fields)
            VALUES (#{row.sourceId}, #{row.batchId}, #{row.collectedAt}, #{row.originRef}, #{row.sourceIdentity}, #{row.contentHash}, #{row.rawFieldsJson})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertSourceRecordIgnore(@Param("row") NewSourceRecordRow row);

    @Select("SELECT id FROM enterprise WHERE enterprise_name = #{enterpriseName} LIMIT 1")
    Long findEnterpriseIdByName(@Param("enterpriseName") String enterpriseName);

    @Insert("""
            INSERT INTO enterprise (enterprise_name, identity_type, identity_value, identity_basis, verified_by_user_id, industry_code, state_code)
            VALUES (#{row.enterpriseName}, NULL, NULL, #{row.identityBasis}, NULL, #{row.industryCode}, 'ACTIVE')
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertBatchEnterprise(@Param("row") NewBatchEnterpriseRow row);

    @Select("SELECT id FROM standard_job WHERE job_name = #{jobName} LIMIT 1")
    Long findStandardJobIdByName(@Param("jobName") String jobName);

    @Insert("""
            INSERT INTO standard_job (job_name, classification_code, state_code)
            VALUES (#{row.jobName}, #{row.classificationCode}, 'ACTIVE')
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertBatchStandardJob(@Param("row") NewBatchStandardJobRow row);

    @Insert("""
            INSERT INTO recruitment_posting (
                enterprise_id, standard_job_id, original_job_name, job_description,
                education_requirement, experience_requirement, salary_text, vacancy_count,
                published_date, published_at, record_state, merged_into_id,
                salary_min, salary_max, education_code, experience_code
            ) VALUES (
                #{row.enterpriseId}, #{row.standardJobId}, #{row.originalJobName}, #{row.jobDescription},
                #{row.educationRequirement}, #{row.experienceRequirement}, #{row.salaryText}, #{row.vacancyCount},
                #{row.publishedDate}, #{row.publishedAt}, 'ACTIVE', NULL,
                #{row.salaryMin}, #{row.salaryMax}, #{row.educationCode}, #{row.experienceCode}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertPosting(@Param("row") NewPostingRow row);

    @Insert("INSERT IGNORE INTO posting_region (posting_id, region_id) VALUES (#{postingId}, #{regionId})")
    int insertPostingRegion(@Param("postingId") long postingId, @Param("regionId") long regionId);

    @Insert("INSERT IGNORE INTO posting_source (source_record_id, posting_id) VALUES (#{sourceRecordId}, #{postingId})")
    int insertPostingSource(@Param("sourceRecordId") long sourceRecordId, @Param("postingId") long postingId);

    @Insert("""
            INSERT INTO quality_event (source_record_id, posting_id, preceding_event_id, rule_code, event_type, score, basis, actor_id, occurred_at)
            VALUES (#{sourceRecordId}, #{postingId}, NULL, #{ruleCode}, #{eventType}, #{score}, #{basis}, NULL, #{occurredAt})
            """)
    int insertQualityEvent(@Param("sourceRecordId") long sourceRecordId,
                           @Param("postingId") Long postingId,
                           @Param("ruleCode") String ruleCode,
                           @Param("eventType") String eventType,
                           @Param("score") BigDecimal score,
                           @Param("basis") String basis,
                           @Param("occurredAt") LocalDateTime occurredAt);

    @Update("UPDATE ingestion_task SET incremental_cursor = #{cursor} WHERE id = #{taskId}")
    int updateTaskCursor(@Param("taskId") long taskId, @Param("cursor") String cursor);

    @Select("SELECT id FROM ingestion_task WHERE method_code = 'SCHEDULED' AND state_code = 'ACTIVE'")
    List<Long> findActiveScheduledTaskIds();

    record BatchRow(
            long id,
            long taskId,
            String inputRef,
            String stateCode,
            LocalDateTime acceptedAt,
            LocalDateTime startedAt,
            LocalDateTime finishedAt,
            String resultCode,
            int totalRows,
            int processedRows,
            int failedRows,
            String failureCode,
            String failureReason,
            String requestId
    ) {
    }

    class NewBatchRow {
        private Long id;
        private final long taskId;
        private final String inputRef;
        private final LocalDateTime acceptedAt;
        private final byte[] requestIdBytes;

        public NewBatchRow(long taskId, String inputRef, LocalDateTime acceptedAt, byte[] requestIdBytes) {
            this.taskId = taskId;
            this.inputRef = inputRef;
            this.acceptedAt = acceptedAt;
            this.requestIdBytes = requestIdBytes;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getTaskId() { return taskId; }
        public String getInputRef() { return inputRef; }
        public LocalDateTime getAcceptedAt() { return acceptedAt; }
        public byte[] getRequestIdBytes() { return requestIdBytes; }
    }

    class NewSourceRecordRow {
        private Long id;
        private final long sourceId;
        private final long batchId;
        private final LocalDateTime collectedAt;
        private final String originRef;
        private final byte[] sourceIdentity;
        private final byte[] contentHash;
        private final String rawFieldsJson;

        public NewSourceRecordRow(long sourceId, long batchId, LocalDateTime collectedAt, String originRef,
                                  byte[] sourceIdentity, byte[] contentHash, String rawFieldsJson) {
            this.sourceId = sourceId;
            this.batchId = batchId;
            this.collectedAt = collectedAt;
            this.originRef = originRef;
            this.sourceIdentity = sourceIdentity;
            this.contentHash = contentHash;
            this.rawFieldsJson = rawFieldsJson;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getSourceId() { return sourceId; }
        public long getBatchId() { return batchId; }
        public LocalDateTime getCollectedAt() { return collectedAt; }
        public String getOriginRef() { return originRef; }
        public byte[] getSourceIdentity() { return sourceIdentity; }
        public byte[] getContentHash() { return contentHash; }
        public String getRawFieldsJson() { return rawFieldsJson; }
    }

    class NewBatchEnterpriseRow {
        private Long id;
        private final String enterpriseName;
        private final String identityBasis;
        private final String industryCode;

        public NewBatchEnterpriseRow(String enterpriseName, String identityBasis, String industryCode) {
            this.enterpriseName = enterpriseName;
            this.identityBasis = identityBasis;
            this.industryCode = industryCode;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getEnterpriseName() { return enterpriseName; }
        public String getIdentityBasis() { return identityBasis; }
        public String getIndustryCode() { return industryCode; }
    }

    class NewBatchStandardJobRow {
        private Long id;
        private final String jobName;
        private final String classificationCode;

        public NewBatchStandardJobRow(String jobName, String classificationCode) {
            this.jobName = jobName;
            this.classificationCode = classificationCode;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getJobName() { return jobName; }
        public String getClassificationCode() { return classificationCode; }
    }

    class NewPostingRow {
        private Long id;
        private final Long enterpriseId;
        private final Long standardJobId;
        private final String originalJobName;
        private final String jobDescription;
        private final String educationRequirement;
        private final String experienceRequirement;
        private final String salaryText;
        private final Integer vacancyCount;
        private final LocalDate publishedDate;
        private final LocalDateTime publishedAt;
        private final Integer salaryMin;
        private final Integer salaryMax;
        private final String educationCode;
        private final String experienceCode;

        public NewPostingRow(Long enterpriseId, Long standardJobId, String originalJobName, String jobDescription,
                             String educationRequirement, String experienceRequirement, String salaryText,
                             Integer vacancyCount, LocalDate publishedDate, LocalDateTime publishedAt,
                             Integer salaryMin, Integer salaryMax, String educationCode, String experienceCode) {
            this.enterpriseId = enterpriseId;
            this.standardJobId = standardJobId;
            this.originalJobName = originalJobName;
            this.jobDescription = jobDescription;
            this.educationRequirement = educationRequirement;
            this.experienceRequirement = experienceRequirement;
            this.salaryText = salaryText;
            this.vacancyCount = vacancyCount;
            this.publishedDate = publishedDate;
            this.publishedAt = publishedAt;
            this.salaryMin = salaryMin;
            this.salaryMax = salaryMax;
            this.educationCode = educationCode;
            this.experienceCode = experienceCode;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getEnterpriseId() { return enterpriseId; }
        public Long getStandardJobId() { return standardJobId; }
        public String getOriginalJobName() { return originalJobName; }
        public String getJobDescription() { return jobDescription; }
        public String getEducationRequirement() { return educationRequirement; }
        public String getExperienceRequirement() { return experienceRequirement; }
        public String getSalaryText() { return salaryText; }
        public Integer getVacancyCount() { return vacancyCount; }
        public LocalDate getPublishedDate() { return publishedDate; }
        public LocalDateTime getPublishedAt() { return publishedAt; }
        public Integer getSalaryMin() { return salaryMin; }
        public Integer getSalaryMax() { return salaryMax; }
        public String getEducationCode() { return educationCode; }
        public String getExperienceCode() { return experienceCode; }
    }
}
