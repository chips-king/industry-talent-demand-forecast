package io.github.chipsking.talentforecast.data.infrastructure.persistence;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface SkillMapper {

    @Select("""
            <script>
            SELECT id,
                   CAST(skill_code AS CHAR CHARACTER SET utf8mb4) AS skillCode,
                   skill_name AS skillName,
                   kind_code AS kindCode,
                   state_code AS stateCode
            FROM skill_tag
            <where>
                <if test="kindCode != null and kindCode != ''"> AND kind_code = #{kindCode} </if>
                <if test="stateCode != null and stateCode != ''"> AND state_code = #{stateCode} </if>
            </where>
            ORDER BY id ASC
            </script>
            """)
    List<SkillTagRow> listSkillTags(@Param("kindCode") String kindCode, @Param("stateCode") String stateCode);

    @Select("""
            SELECT id,
                   CAST(skill_code AS CHAR CHARACTER SET utf8mb4) AS skillCode,
                   skill_name AS skillName,
                   kind_code AS kindCode,
                   state_code AS stateCode
            FROM skill_tag
            WHERE id = #{skillId}
            LIMIT 1
            """)
    SkillTagRow findSkillTagById(@Param("skillId") long skillId);

    @Insert("""
            INSERT INTO skill_tag (skill_code, skill_name, kind_code, state_code)
            VALUES (#{row.skillCodeBytes}, #{row.skillName}, #{row.kindCode}, #{row.stateCode})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertSkillTag(@Param("row") NewSkillTagRow row);

    @Update("""
            UPDATE skill_tag
            SET skill_name = #{skillName},
                kind_code = #{kindCode},
                state_code = #{stateCode}
            WHERE id = #{skillId}
            """)
    int updateSkillTag(@Param("skillId") long skillId,
                       @Param("skillName") String skillName,
                       @Param("kindCode") String kindCode,
                       @Param("stateCode") String stateCode);

    @Select("""
            SELECT id, original_job_name AS originalJobName, job_description AS jobDescription,
                   record_state AS recordState
            FROM recruitment_posting
            WHERE id = #{postingId}
            LIMIT 1
            """)
    PostingTextRow findPostingTextById(@Param("postingId") long postingId);

    @Select("""
            SELECT id
            FROM recruitment_posting
            WHERE record_state = 'ACTIVE'
              AND merged_into_id IS NULL
              AND job_description IS NOT NULL
              AND TRIM(job_description) <> ''
            ORDER BY id ASC
            LIMIT #{limit}
            """)
    List<Long> findActivePostingIdsForExtraction(@Param("limit") int limit);

    @Select("""
            SELECT ps.posting_id AS postingId,
                   ps.skill_id AS skillId,
                   st.skill_name AS skillName,
                   st.kind_code AS kindCode,
                   ps.source_record_id AS sourceRecordId,
                   ps.model_config_version_id AS modelConfigVersionId,
                   ps.evidence,
                   ps.state_code AS stateCode
            FROM posting_skill ps
            JOIN skill_tag st ON ps.skill_id = st.id
            WHERE ps.posting_id = #{postingId}
            ORDER BY ps.skill_id ASC
            """)
    List<PostingSkillRow> findPostingSkills(@Param("postingId") long postingId);

    @Select("""
            SELECT posting_id AS postingId,
                   skill_id AS skillId,
                   source_record_id AS sourceRecordId,
                   model_config_version_id AS modelConfigVersionId,
                   evidence,
                   state_code AS stateCode
            FROM posting_skill
            WHERE posting_id = #{postingId} AND skill_id = #{skillId}
            LIMIT 1
            """)
    PostingSkillLinkRow findPostingSkillLink(@Param("postingId") long postingId, @Param("skillId") long skillId);

    @Insert("""
            INSERT INTO posting_skill (posting_id, skill_id, source_record_id, model_config_version_id, evidence, state_code)
            VALUES (#{postingId}, #{skillId}, #{sourceRecordId}, #{modelConfigVersionId}, #{evidence}, #{stateCode})
            ON DUPLICATE KEY UPDATE
                source_record_id = VALUES(source_record_id),
                model_config_version_id = VALUES(model_config_version_id),
                evidence = VALUES(evidence),
                state_code = VALUES(state_code)
            """)
    int upsertPostingSkill(@Param("postingId") long postingId,
                           @Param("skillId") long skillId,
                           @Param("sourceRecordId") Long sourceRecordId,
                           @Param("modelConfigVersionId") Long modelConfigVersionId,
                           @Param("evidence") String evidence,
                           @Param("stateCode") String stateCode);

    @Insert("""
            INSERT INTO skill_extraction_job (
                model_config_version_id, filter_scope, state_code, total_count, processed_count, failed_count,
                accepted_at, request_id
            ) VALUES (
                #{row.modelConfigVersionId}, #{row.filterScopeJson}, 'QUEUED', #{row.totalCount}, 0, 0,
                #{row.acceptedAt}, #{row.requestIdBytes}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertExtractionJob(@Param("row") NewExtractionJobRow row);

    @Select("""
            SELECT id,
                   model_config_version_id AS modelConfigVersionId,
                   CAST(filter_scope AS CHAR CHARACTER SET utf8mb4) AS filterScopeJson,
                   state_code AS stateCode,
                   total_count AS totalCount,
                   processed_count AS processedCount,
                   failed_count AS failedCount,
                   accepted_at AS acceptedAt,
                   started_at AS startedAt,
                   finished_at AS finishedAt,
                   failure_code AS failureCode,
                   failure_reason AS failureReason,
                   CAST(request_id AS CHAR CHARACTER SET utf8mb4) AS requestId
            FROM skill_extraction_job
            WHERE id = #{jobId}
            LIMIT 1
            """)
    ExtractionJobRow findJobById(@Param("jobId") long jobId);

    @Update("""
            UPDATE skill_extraction_job
            SET state_code = 'RUNNING',
                started_at = #{claimedStartedAt}
            WHERE id = #{jobId}
              AND (state_code = 'QUEUED'
                   OR (state_code = 'RUNNING' AND started_at < NOW(6) - INTERVAL 15 MINUTE))
            """)
    int claimJobForExecution(@Param("jobId") long jobId, @Param("claimedStartedAt") LocalDateTime claimedStartedAt);

    @Update("""
            UPDATE skill_extraction_job
            SET processed_count = #{processedCount},
                failed_count = #{failedCount}
            WHERE id = #{jobId}
              AND state_code = 'RUNNING'
              AND started_at = #{claimedStartedAt}
            """)
    int updateJobProgress(@Param("jobId") long jobId,
                          @Param("claimedStartedAt") LocalDateTime claimedStartedAt,
                          @Param("processedCount") int processedCount,
                          @Param("failedCount") int failedCount);

    @Update("""
            UPDATE skill_extraction_job
            SET state_code = 'SUCCEEDED',
                finished_at = #{finishedAt},
                processed_count = #{processedCount},
                failed_count = #{failedCount},
                failure_code = NULL,
                failure_reason = NULL
            WHERE id = #{jobId}
              AND state_code = 'RUNNING'
              AND started_at = #{claimedStartedAt}
            """)
    int completeJobSucceeded(@Param("jobId") long jobId,
                             @Param("claimedStartedAt") LocalDateTime claimedStartedAt,
                             @Param("finishedAt") LocalDateTime finishedAt,
                             @Param("processedCount") int processedCount,
                             @Param("failedCount") int failedCount);

    @Update("""
            UPDATE skill_extraction_job
            SET state_code = 'FAILED',
                finished_at = #{finishedAt},
                failure_code = #{failureCode},
                failure_reason = #{failureReason},
                processed_count = #{processedCount},
                failed_count = #{failedCount}
            WHERE id = #{jobId}
              AND state_code = 'RUNNING'
              AND started_at = #{claimedStartedAt}
            """)
    int completeJobFailed(@Param("jobId") long jobId,
                          @Param("claimedStartedAt") LocalDateTime claimedStartedAt,
                          @Param("failureCode") String failureCode,
                          @Param("failureReason") String failureReason,
                          @Param("finishedAt") LocalDateTime finishedAt,
                          @Param("processedCount") int processedCount,
                          @Param("failedCount") int failedCount);

    @Update("""
            UPDATE skill_extraction_job
            SET state_code = 'QUEUED',
                started_at = NULL
            WHERE id = #{jobId}
              AND state_code = 'RUNNING'
              AND started_at = #{claimedStartedAt}
            """)
    int rollbackJobToQueued(@Param("jobId") long jobId, @Param("claimedStartedAt") LocalDateTime claimedStartedAt);

    record SkillTagRow(long id, String skillCode, String skillName, String kindCode, String stateCode) {}

    class NewSkillTagRow {
        private Long id;
        private final byte[] skillCodeBytes;
        private final String skillName;
        private final String kindCode;
        private final String stateCode;

        public NewSkillTagRow(byte[] skillCodeBytes, String skillName, String kindCode, String stateCode) {
            this.skillCodeBytes = skillCodeBytes;
            this.skillName = skillName;
            this.kindCode = kindCode;
            this.stateCode = stateCode;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public byte[] getSkillCodeBytes() { return skillCodeBytes; }
        public String getSkillName() { return skillName; }
        public String getKindCode() { return kindCode; }
        public String getStateCode() { return stateCode; }
    }

    record PostingTextRow(long id, String originalJobName, String jobDescription, String recordState) {}
    record PostingSkillRow(long postingId, long skillId, String skillName, String kindCode,
                           Long sourceRecordId, Long modelConfigVersionId, String evidence, String stateCode) {}
    record PostingSkillLinkRow(long postingId, long skillId, Long sourceRecordId, Long modelConfigVersionId,
                               String evidence, String stateCode) {}
    record ExtractionJobRow(long id, long modelConfigVersionId, String filterScopeJson, String stateCode,
                            int totalCount, int processedCount, int failedCount, LocalDateTime acceptedAt,
                            LocalDateTime startedAt, LocalDateTime finishedAt, String failureCode,
                            String failureReason, String requestId) {}

    class NewExtractionJobRow {
        private Long id;
        private final long modelConfigVersionId;
        private final String filterScopeJson;
        private final int totalCount;
        private final LocalDateTime acceptedAt;
        private final byte[] requestIdBytes;

        public NewExtractionJobRow(long modelConfigVersionId, String filterScopeJson, int totalCount,
                                   LocalDateTime acceptedAt, byte[] requestIdBytes) {
            this.modelConfigVersionId = modelConfigVersionId;
            this.filterScopeJson = filterScopeJson;
            this.totalCount = totalCount;
            this.acceptedAt = acceptedAt;
            this.requestIdBytes = requestIdBytes;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getModelConfigVersionId() { return modelConfigVersionId; }
        public String getFilterScopeJson() { return filterScopeJson; }
        public int getTotalCount() { return totalCount; }
        public LocalDateTime getAcceptedAt() { return acceptedAt; }
        public byte[] getRequestIdBytes() { return requestIdBytes; }
    }
}
