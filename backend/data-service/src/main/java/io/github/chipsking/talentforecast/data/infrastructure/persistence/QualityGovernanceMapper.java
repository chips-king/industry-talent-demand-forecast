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
public interface QualityGovernanceMapper {

    @Select("""
            <script>
            SELECT id,
                   source_record_id AS sourceRecordId,
                   posting_id AS postingId,
                   preceding_event_id AS precedingEventId,
                   rule_code AS ruleCode,
                   event_type AS eventType,
                   score,
                   basis,
                   actor_id AS actorId,
                   occurred_at AS occurredAt
            FROM quality_event
            <where>
                <if test="postingId != null"> AND posting_id = #{postingId} </if>
                <if test="sourceRecordId != null"> AND source_record_id = #{sourceRecordId} </if>
                <if test="ruleCode != null and ruleCode != ''"> AND rule_code = #{ruleCode} </if>
                <if test="eventType != null and eventType != ''"> AND event_type = #{eventType} </if>
                <if test="cursorId != null"> AND id &lt; #{cursorId} </if>
            </where>
            ORDER BY id DESC
            LIMIT #{limitPlusOne}
            </script>
            """)
    List<QualityEventRow> queryQualityEvents(@Param("postingId") Long postingId,
                                             @Param("sourceRecordId") Long sourceRecordId,
                                             @Param("ruleCode") String ruleCode,
                                             @Param("eventType") String eventType,
                                             @Param("cursorId") Long cursorId,
                                             @Param("limitPlusOne") int limitPlusOne);

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM quality_event
            <where>
                <if test="postingId != null"> AND posting_id = #{postingId} </if>
                <if test="sourceRecordId != null"> AND source_record_id = #{sourceRecordId} </if>
                <if test="ruleCode != null and ruleCode != ''"> AND rule_code = #{ruleCode} </if>
                <if test="eventType != null and eventType != ''"> AND event_type = #{eventType} </if>
            </where>
            </script>
            """)
    long countQualityEvents(@Param("postingId") Long postingId,
                            @Param("sourceRecordId") Long sourceRecordId,
                            @Param("ruleCode") String ruleCode,
                            @Param("eventType") String eventType);

    @Select("""
            SELECT id,
                   source_record_id AS sourceRecordId,
                   posting_id AS postingId,
                   preceding_event_id AS precedingEventId,
                   rule_code AS ruleCode,
                   event_type AS eventType,
                   score,
                   basis,
                   actor_id AS actorId,
                   occurred_at AS occurredAt
            FROM quality_event
            WHERE id = #{id}
            LIMIT 1
            """)
    QualityEventRow findQualityEventById(@Param("id") long id);

    @Insert("""
            INSERT INTO quality_event (
                source_record_id, posting_id, preceding_event_id, rule_code, event_type,
                score, basis, actor_id, occurred_at
            ) VALUES (
                #{row.sourceRecordId}, #{row.postingId}, #{row.precedingEventId}, #{row.ruleCode}, #{row.eventType},
                #{row.score}, #{row.basis}, #{row.actorId}, #{row.occurredAt}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertQualityEvent(@Param("row") NewQualityEventRow row);

    @Select("""
            SELECT id, source_id AS sourceId, batch_id AS batchId, collected_at AS collectedAt,
                   origin_ref AS originRef, CAST(raw_fields AS CHAR CHARACTER SET utf8mb4) AS rawFields
            FROM source_record
            WHERE id = #{sourceRecordId}
            LIMIT 1
            """)
    SourceRecordRow findSourceRecordById(@Param("sourceRecordId") long sourceRecordId);

    @Select("""
            SELECT source_record_id
            FROM posting_source
            WHERE posting_id = #{postingId}
            ORDER BY source_record_id ASC
            LIMIT 1
            """)
    Long findFirstSourceRecordIdByPosting(@Param("postingId") long postingId);

    @Select("""
            SELECT id, enterprise_id AS enterpriseId, standard_job_id AS standardJobId,
                   original_job_name AS originalJobName, job_description AS jobDescription,
                   published_date AS publishedDate, record_state AS recordState,
                   merged_into_id AS mergedIntoId, salary_min AS salaryMin, salary_max AS salaryMax
            FROM recruitment_posting
            WHERE id = #{postingId}
            LIMIT 1
            """)
    PostingRow findPostingById(@Param("postingId") long postingId);

    @Select("""
            SELECT id, enterprise_id AS enterpriseId, standard_job_id AS standardJobId,
                   original_job_name AS originalJobName, job_description AS jobDescription,
                   published_date AS publishedDate, record_state AS recordState,
                   merged_into_id AS mergedIntoId, salary_min AS salaryMin, salary_max AS salaryMax
            FROM recruitment_posting
            WHERE id = #{postingId}
            FOR UPDATE
            """)
    PostingRow findPostingForUpdate(@Param("postingId") long postingId);

    @Select("""
            SELECT COUNT(*)
            FROM recruitment_posting
            WHERE id <> #{postingId}
              AND record_state = 'ACTIVE'
              AND merged_into_id IS NULL
              AND enterprise_id = #{enterpriseId}
              AND original_job_name = #{originalJobName}
              AND published_date = #{publishedDate}
            """)
    int countActiveDuplicates(@Param("postingId") long postingId,
                              @Param("enterpriseId") long enterpriseId,
                              @Param("originalJobName") String originalJobName,
                              @Param("publishedDate") LocalDate publishedDate);

    @Update("""
            UPDATE recruitment_posting
            SET record_state = 'MERGED',
                merged_into_id = #{targetPostingId}
            WHERE id = #{candidatePostingId}
              AND record_state = 'ACTIVE'
              AND merged_into_id IS NULL
            """)
    int mergeCandidatePosting(@Param("candidatePostingId") long candidatePostingId,
                              @Param("targetPostingId") long targetPostingId);

    @Insert("""
            INSERT INTO posting_merge_review (
                candidate_posting_id, target_posting_id, reviewer_id, decision_code, evidence, reviewed_at
            ) VALUES (
                #{row.candidatePostingId}, #{row.targetPostingId}, #{row.reviewerId},
                #{row.decisionCode}, #{row.evidenceJson}, #{row.reviewedAt}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertMergeReview(@Param("row") NewMergeReviewRow row);

    @Select("""
            SELECT id
            FROM recruitment_posting
            WHERE merged_into_id = #{targetPostingId}
            ORDER BY id ASC
            """)
    List<Long> findMergedChildPostingIds(@Param("targetPostingId") long targetPostingId);

    @Select("""
            SELECT DISTINCT
                   sr.id AS sourceRecordId,
                   ps.posting_id AS attachedPostingId,
                   ds.id AS sourceId,
                   CAST(ds.source_key AS CHAR CHARACTER SET utf8mb4) AS sourceKey,
                   ds.source_name AS sourceName,
                   ds.channel AS channel,
                   ds.compliance_basis AS complianceBasis,
                   sr.batch_id AS batchId,
                   sr.origin_ref AS originRef,
                   sr.collected_at AS collectedAt
            FROM posting_source ps
            JOIN source_record sr ON ps.source_record_id = sr.id
            JOIN data_source ds ON sr.source_id = ds.id
            WHERE ps.posting_id = #{postingId}
               OR ps.posting_id IN (
                   SELECT id FROM recruitment_posting WHERE merged_into_id = #{postingId}
               )
            ORDER BY sr.id ASC
            """)
    List<ProvenanceSourceRow> findProvenanceSources(@Param("postingId") long postingId);

    record QualityEventRow(
            long id,
            long sourceRecordId,
            Long postingId,
            Long precedingEventId,
            String ruleCode,
            String eventType,
            BigDecimal score,
            String basis,
            Long actorId,
            LocalDateTime occurredAt
    ) {
    }

    class NewQualityEventRow {
        private Long id;
        private final long sourceRecordId;
        private final Long postingId;
        private final Long precedingEventId;
        private final String ruleCode;
        private final String eventType;
        private final BigDecimal score;
        private final String basis;
        private final Long actorId;
        private final LocalDateTime occurredAt;

        public NewQualityEventRow(long sourceRecordId, Long postingId, Long precedingEventId, String ruleCode,
                                  String eventType, BigDecimal score, String basis, Long actorId, LocalDateTime occurredAt) {
            this.sourceRecordId = sourceRecordId;
            this.postingId = postingId;
            this.precedingEventId = precedingEventId;
            this.ruleCode = ruleCode;
            this.eventType = eventType;
            this.score = score;
            this.basis = basis;
            this.actorId = actorId;
            this.occurredAt = occurredAt;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getSourceRecordId() { return sourceRecordId; }
        public Long getPostingId() { return postingId; }
        public Long getPrecedingEventId() { return precedingEventId; }
        public String getRuleCode() { return ruleCode; }
        public String getEventType() { return eventType; }
        public BigDecimal getScore() { return score; }
        public String getBasis() { return basis; }
        public Long getActorId() { return actorId; }
        public LocalDateTime getOccurredAt() { return occurredAt; }
    }

    record SourceRecordRow(long id, long sourceId, long batchId, LocalDateTime collectedAt, String originRef, String rawFields) {}

    record PostingRow(
            long id,
            Long enterpriseId,
            Long standardJobId,
            String originalJobName,
            String jobDescription,
            LocalDate publishedDate,
            String recordState,
            Long mergedIntoId,
            Integer salaryMin,
            Integer salaryMax
    ) {}

    class NewMergeReviewRow {
        private Long id;
        private final long candidatePostingId;
        private final long targetPostingId;
        private final long reviewerId;
        private final String decisionCode;
        private final String evidenceJson;
        private final LocalDateTime reviewedAt;

        public NewMergeReviewRow(long candidatePostingId, long targetPostingId, long reviewerId,
                                 String decisionCode, String evidenceJson, LocalDateTime reviewedAt) {
            this.candidatePostingId = candidatePostingId;
            this.targetPostingId = targetPostingId;
            this.reviewerId = reviewerId;
            this.decisionCode = decisionCode;
            this.evidenceJson = evidenceJson;
            this.reviewedAt = reviewedAt;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getCandidatePostingId() { return candidatePostingId; }
        public long getTargetPostingId() { return targetPostingId; }
        public long getReviewerId() { return reviewerId; }
        public String getDecisionCode() { return decisionCode; }
        public String getEvidenceJson() { return evidenceJson; }
        public LocalDateTime getReviewedAt() { return reviewedAt; }
    }

    record ProvenanceSourceRow(
            long sourceRecordId,
            long attachedPostingId,
            long sourceId,
            String sourceKey,
            String sourceName,
            String channel,
            String complianceBasis,
            long batchId,
            String originRef,
            LocalDateTime collectedAt
    ) {}
}
