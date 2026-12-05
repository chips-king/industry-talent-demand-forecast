package io.github.chipsking.talentforecast.user.infrastructure.persistence;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface CriticalOperationMapper {

    @Insert("""
            INSERT INTO critical_operation (initiator_id, operation_code, target_ref, requested_at, state_code)
            VALUES (#{row.initiatorId}, #{row.operationCode}, #{row.targetRef}, #{row.requestedAt}, #{row.stateCode})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertOperation(@Param("row") NewCriticalOperationRow row);

    @Select("""
            SELECT id, initiator_id AS initiatorId, operation_code AS operationCode,
                   target_ref AS targetRef, requested_at AS requestedAt, state_code AS stateCode
            FROM critical_operation
            WHERE id = #{operationId}
            LIMIT 1
            """)
    CriticalOperationRow findById(@Param("operationId") long operationId);

    @Select("""
            SELECT id, initiator_id AS initiatorId, operation_code AS operationCode,
                   target_ref AS targetRef, requested_at AS requestedAt, state_code AS stateCode
            FROM critical_operation
            WHERE id = #{operationId}
            FOR UPDATE
            """)
    CriticalOperationRow findByIdForUpdate(@Param("operationId") long operationId);

    @Select("""
            <script>
            SELECT id, initiator_id AS initiatorId, operation_code AS operationCode,
                   target_ref AS targetRef, requested_at AS requestedAt, state_code AS stateCode
            FROM critical_operation
            <where>
              <if test="stateCode != null and stateCode != ''"> AND state_code = #{stateCode} </if>
              <if test="cursor != null"> AND id &lt; #{cursor} </if>
            </where>
            ORDER BY id DESC
            LIMIT #{limitPlusOne}
            </script>
            """)
    List<CriticalOperationRow> queryOperations(@Param("stateCode") String stateCode,
                                               @Param("cursor") Long cursor,
                                               @Param("limitPlusOne") int limitPlusOne);

    @Select("""
            <script>
            SELECT COUNT(*) FROM critical_operation
            <where>
              <if test="stateCode != null and stateCode != ''"> AND state_code = #{stateCode} </if>
            </where>
            </script>
            """)
    long countOperations(@Param("stateCode") String stateCode);

    @Update("UPDATE critical_operation SET state_code = #{stateCode} WHERE id = #{operationId}")
    int updateState(@Param("operationId") long operationId, @Param("stateCode") String stateCode);

    @Insert("""
            INSERT INTO critical_review (operation_id, reviewer_id, decision_code, reason, reviewed_at)
            VALUES (#{operationId}, #{reviewerId}, #{decisionCode}, #{reason}, #{reviewedAt})
            """)
    int insertReview(@Param("operationId") long operationId,
                     @Param("reviewerId") long reviewerId,
                     @Param("decisionCode") String decisionCode,
                     @Param("reason") String reason,
                     @Param("reviewedAt") LocalDateTime reviewedAt);

    @Select("""
            SELECT operation_id AS operationId, reviewer_id AS reviewerId, decision_code AS decisionCode,
                   reason, reviewed_at AS reviewedAt
            FROM critical_review
            WHERE operation_id = #{operationId}
            ORDER BY reviewed_at ASC
            """)
    List<CriticalReviewRow> findReviewsByOperationId(@Param("operationId") long operationId);

    @Select("""
            SELECT COUNT(*)
            FROM critical_review
            WHERE operation_id = #{operationId} AND decision_code = 'APPROVED'
            """)
    int countApprovedReviews(@Param("operationId") long operationId);

    record CriticalOperationRow(long id, long initiatorId, String operationCode, String targetRef,
                                LocalDateTime requestedAt, String stateCode) {}

    record CriticalReviewRow(long operationId, long reviewerId, String decisionCode, String reason,
                             LocalDateTime reviewedAt) {}

    class NewCriticalOperationRow {
        private Long id;
        private final long initiatorId;
        private final String operationCode;
        private final String targetRef;
        private final LocalDateTime requestedAt;
        private final String stateCode;

        public NewCriticalOperationRow(long initiatorId, String operationCode, String targetRef,
                                       LocalDateTime requestedAt, String stateCode) {
            this.initiatorId = initiatorId;
            this.operationCode = operationCode;
            this.targetRef = targetRef;
            this.requestedAt = requestedAt;
            this.stateCode = stateCode;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getInitiatorId() { return initiatorId; }
        public String getOperationCode() { return operationCode; }
        public String getTargetRef() { return targetRef; }
        public LocalDateTime getRequestedAt() { return requestedAt; }
        public String getStateCode() { return stateCode; }
    }
}
