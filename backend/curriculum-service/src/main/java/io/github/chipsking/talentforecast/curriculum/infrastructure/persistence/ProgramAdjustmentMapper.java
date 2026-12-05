package io.github.chipsking.talentforecast.curriculum.infrastructure.persistence;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ProgramAdjustmentMapper {

    @Select("""
            SELECT id,
                   CAST(program_code AS CHAR CHARACTER SET utf8mb4) AS programCode,
                   program_name AS programName,
                   direction_name AS directionName
            FROM program
            WHERE id = #{id}
            LIMIT 1
            """)
    ProgramRow findProgramById(@Param("id") long id);

    @Select("""
            SELECT id
            FROM practice_project
            WHERE id = #{id}
            LIMIT 1
            """)
    Long findPracticeProjectId(@Param("id") long id);

    @Insert("""
            INSERT INTO program_adjustment (program_id, report_id, delivery_year, suggestion, review_state)
            VALUES (#{programId}, #{reportId}, #{deliveryYear}, #{suggestion}, 'PENDING')
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertAdjustment(NewAdjustmentRow row);

    @Insert("""
            INSERT INTO adjustment_project (adjustment_id, project_id)
            VALUES (#{adjustmentId}, #{projectId})
            """)
    int insertAdjustmentProject(@Param("adjustmentId") long adjustmentId, @Param("projectId") long projectId);

    @Select("""
            SELECT pa.id,
                   pa.program_id AS programId,
                   CAST(p.program_code AS CHAR CHARACTER SET utf8mb4) AS programCode,
                   p.program_name AS programName,
                   pa.report_id AS reportId,
                   pa.reviewer_id AS reviewerId,
                   pa.delivery_year AS deliveryYear,
                   pa.suggestion,
                   pa.review_state AS reviewState,
                   pa.reviewed_at AS reviewedAt
            FROM program_adjustment pa
            JOIN program p ON p.id = pa.program_id
            WHERE pa.id = #{id}
            LIMIT 1
            """)
    AdjustmentRow findById(@Param("id") long id);

    @Select("""
            <script>
            SELECT pa.id,
                   pa.program_id AS programId,
                   CAST(p.program_code AS CHAR CHARACTER SET utf8mb4) AS programCode,
                   p.program_name AS programName,
                   pa.report_id AS reportId,
                   pa.reviewer_id AS reviewerId,
                   pa.delivery_year AS deliveryYear,
                   pa.suggestion,
                   pa.review_state AS reviewState,
                   pa.reviewed_at AS reviewedAt
            FROM program_adjustment pa
            JOIN program p ON p.id = pa.program_id
            <where>
              <if test="programId != null">AND pa.program_id = #{programId}</if>
              <if test="deliveryYear != null">AND pa.delivery_year = #{deliveryYear}</if>
              <if test="reviewState != null">AND pa.review_state = #{reviewState}</if>
              <if test="cursor != null">AND pa.id &lt; #{cursor}</if>
            </where>
            ORDER BY pa.id DESC
            LIMIT #{limitPlusOne}
            </script>
            """)
    List<AdjustmentRow> queryAdjustments(@Param("programId") Long programId,
                                         @Param("deliveryYear") Integer deliveryYear,
                                         @Param("reviewState") String reviewState,
                                         @Param("cursor") Long cursor,
                                         @Param("limitPlusOne") int limitPlusOne);

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM program_adjustment pa
            <where>
              <if test="programId != null">AND pa.program_id = #{programId}</if>
              <if test="deliveryYear != null">AND pa.delivery_year = #{deliveryYear}</if>
              <if test="reviewState != null">AND pa.review_state = #{reviewState}</if>
            </where>
            </script>
            """)
    long countAdjustments(@Param("programId") Long programId,
                          @Param("deliveryYear") Integer deliveryYear,
                          @Param("reviewState") String reviewState);

    @Select("""
            SELECT project_id
            FROM adjustment_project
            WHERE adjustment_id = #{adjustmentId}
            ORDER BY project_id ASC
            """)
    List<Long> findProjectIdsByAdjustmentId(@Param("adjustmentId") long adjustmentId);

    @Update("""
            UPDATE program_adjustment
            SET review_state = #{reviewState},
                reviewer_id = #{reviewerId},
                reviewed_at = #{reviewedAt}
            WHERE id = #{id} AND review_state = 'PENDING'
            """)
    int markReviewedIfPending(@Param("id") long id,
                              @Param("reviewState") String reviewState,
                              @Param("reviewerId") long reviewerId,
                              @Param("reviewedAt") LocalDateTime reviewedAt);

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM program_adjustment
            WHERE delivery_year = #{deliveryYear}
              AND review_state = 'CONFIRMED'
              <if test="programId != null">AND program_id = #{programId}</if>
            </script>
            """)
    long countConfirmedAdjustments(@Param("programId") Long programId, @Param("deliveryYear") int deliveryYear);

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM adjustment_project ap
            JOIN program_adjustment pa ON pa.id = ap.adjustment_id
            WHERE pa.delivery_year = #{deliveryYear}
              AND pa.review_state = 'CONFIRMED'
              <if test="programId != null">AND pa.program_id = #{programId}</if>
            </script>
            """)
    long countConfirmedLinkedProjects(@Param("programId") Long programId, @Param("deliveryYear") int deliveryYear);

    record ProgramRow(long id, String programCode, String programName, String directionName) {}

    record AdjustmentRow(
            long id,
            long programId,
            String programCode,
            String programName,
            Long reportId,
            Long reviewerId,
            int deliveryYear,
            String suggestion,
            String reviewState,
            LocalDateTime reviewedAt
    ) {}

    class NewAdjustmentRow {
        private Long id;
        private final long programId;
        private final Long reportId;
        private final int deliveryYear;
        private final String suggestion;

        public NewAdjustmentRow(long programId, Long reportId, int deliveryYear, String suggestion) {
            this.programId = programId;
            this.reportId = reportId;
            this.deliveryYear = deliveryYear;
            this.suggestion = suggestion;
        }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getProgramId() { return programId; }
        public Long getReportId() { return reportId; }
        public int getDeliveryYear() { return deliveryYear; }
        public String getSuggestion() { return suggestion; }
    }
}
