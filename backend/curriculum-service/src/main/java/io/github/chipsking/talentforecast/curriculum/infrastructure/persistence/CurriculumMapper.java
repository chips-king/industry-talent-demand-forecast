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
public interface CurriculumMapper {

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
            <script>
            SELECT cs.id,
                   cs.program_id AS programId,
                   CAST(p.program_code AS CHAR CHARACTER SET utf8mb4) AS programCode,
                   p.program_name AS programName,
                   p.direction_name AS directionName,
                   cs.scheme_name AS schemeName,
                   CAST(cs.scheme_version AS CHAR CHARACTER SET utf8mb4) AS schemeVersion
            FROM curriculum_scheme cs
            JOIN program p ON p.id = cs.program_id
            <where>
              <if test="programId != null">AND cs.program_id = #{programId}</if>
              <if test="programCodeBytes != null">AND p.program_code = #{programCodeBytes}</if>
            </where>
            ORDER BY cs.id ASC
            </script>
            """)
    List<SchemeRow> querySchemes(@Param("programId") Long programId, @Param("programCodeBytes") byte[] programCodeBytes);

    @Select("""
            SELECT cs.id,
                   cs.program_id AS programId,
                   CAST(p.program_code AS CHAR CHARACTER SET utf8mb4) AS programCode,
                   p.program_name AS programName,
                   p.direction_name AS directionName,
                   cs.scheme_name AS schemeName,
                   CAST(cs.scheme_version AS CHAR CHARACTER SET utf8mb4) AS schemeVersion
            FROM curriculum_scheme cs
            JOIN program p ON p.id = cs.program_id
            WHERE cs.id = #{id}
            LIMIT 1
            """)
    SchemeRow findSchemeById(@Param("id") long id);

    @Insert("""
            INSERT INTO curriculum_scheme (program_id, scheme_name, scheme_version)
            VALUES (#{programId}, #{schemeName}, #{schemeVersionBytes})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertScheme(NewSchemeRow row);

    @Insert("""
            INSERT INTO curriculum_course (scheme_id, course_id)
            VALUES (#{schemeId}, #{courseId})
            """)
    int insertCurriculumCourse(@Param("schemeId") long schemeId, @Param("courseId") long courseId);

    @Select("""
            SELECT c.id,
                   CAST(c.course_code AS CHAR CHARACTER SET utf8mb4) AS courseCode,
                   c.course_name AS courseName,
                   c.current_revision_id AS currentRevisionId,
                   c.state_code AS stateCode
            FROM curriculum_course cc
            JOIN course c ON c.id = cc.course_id
            WHERE cc.scheme_id = #{schemeId}
            ORDER BY c.id ASC
            """)
    List<CourseRow> findCoursesBySchemeId(@Param("schemeId") long schemeId);

    @Select("""
            SELECT id,
                   CAST(course_code AS CHAR CHARACTER SET utf8mb4) AS courseCode,
                   course_name AS courseName,
                   current_revision_id AS currentRevisionId,
                   state_code AS stateCode
            FROM course
            WHERE id = #{id}
            LIMIT 1
            """)
    CourseRow findCourseById(@Param("id") long id);

    @Select("""
            SELECT id,
                   CAST(course_code AS CHAR CHARACTER SET utf8mb4) AS courseCode,
                   course_name AS courseName,
                   current_revision_id AS currentRevisionId,
                   state_code AS stateCode
            FROM course
            WHERE id = #{id}
            FOR UPDATE
            """)
    CourseRow findCourseByIdForUpdate(@Param("id") long id);

    @Select("""
            SELECT id,
                   course_id AS courseId,
                   source_submission_id AS sourceSubmissionId,
                   revision_no AS revisionNo,
                   content,
                   effective_at AS effectiveAt
            FROM course_revision
            WHERE id = #{id}
            LIMIT 1
            """)
    RevisionRow findRevisionById(@Param("id") long id);

    @Select("""
            SELECT COALESCE(MAX(revision_no), 0) + 1
            FROM course_revision
            WHERE course_id = #{courseId}
            """)
    int nextRevisionNo(@Param("courseId") long courseId);

    @Insert("""
            INSERT INTO course_revision (course_id, source_submission_id, revision_no, content, effective_at)
            VALUES (#{courseId}, #{sourceSubmissionId}, #{revisionNo}, #{content}, #{effectiveAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertRevision(NewRevisionRow row);

    @Update("""
            UPDATE course
            SET current_revision_id = #{revisionId}
            WHERE id = #{courseId}
              AND current_revision_id <=> #{expectedRevisionId}
            """)
    int updateCurrentRevisionOptimistic(@Param("courseId") long courseId,
                                        @Param("expectedRevisionId") Long expectedRevisionId,
                                        @Param("revisionId") long revisionId);

    @Insert("""
            INSERT INTO knowledge_skill_point (course_revision_id, point_name, content)
            VALUES (#{courseRevisionId}, #{pointName}, #{content})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertKnowledgePoint(NewKnowledgePointRow row);

    @Select("""
            SELECT id,
                   course_revision_id AS courseRevisionId,
                   point_name AS pointName,
                   content
            FROM knowledge_skill_point
            WHERE course_revision_id = #{revisionId}
            ORDER BY id ASC
            """)
    List<KnowledgePointRow> findKnowledgePointsByRevisionId(@Param("revisionId") long revisionId);

    @Insert("""
            INSERT INTO course_update_submission (course_id, previous_submission_id, submitter_id, proposal_content, submitted_at)
            VALUES (#{courseId}, #{previousSubmissionId}, #{submitterId}, #{proposalContent}, #{submittedAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertSubmission(NewSubmissionRow row);

    @Select("""
            SELECT s.id,
                   s.course_id AS courseId,
                   CAST(c.course_code AS CHAR CHARACTER SET utf8mb4) AS courseCode,
                   c.course_name AS courseName,
                   s.previous_submission_id AS previousSubmissionId,
                   s.submitter_id AS submitterId,
                   s.proposal_content AS proposalContent,
                   s.submitted_at AS submittedAt,
                   r.reviewer_id AS reviewerId,
                   r.decision_code AS decisionCode,
                   r.reason AS reason,
                   r.reviewed_at AS reviewedAt
            FROM course_update_submission s
            JOIN course c ON c.id = s.course_id
            LEFT JOIN course_update_review r ON r.submission_id = s.id
            WHERE s.id = #{id}
            LIMIT 1
            """)
    SubmissionRow findSubmissionById(@Param("id") long id);

    @Select("""
            <script>
            SELECT s.id,
                   s.course_id AS courseId,
                   CAST(c.course_code AS CHAR CHARACTER SET utf8mb4) AS courseCode,
                   c.course_name AS courseName,
                   s.previous_submission_id AS previousSubmissionId,
                   s.submitter_id AS submitterId,
                   s.proposal_content AS proposalContent,
                   s.submitted_at AS submittedAt,
                   r.reviewer_id AS reviewerId,
                   r.decision_code AS decisionCode,
                   r.reason AS reason,
                   r.reviewed_at AS reviewedAt
            FROM course_update_submission s
            JOIN course c ON c.id = s.course_id
            LEFT JOIN course_update_review r ON r.submission_id = s.id
            <where>
              <if test="courseId != null">AND s.course_id = #{courseId}</if>
              <if test="cursor != null">AND s.id &lt; #{cursor}</if>
            </where>
            ORDER BY s.id DESC
            LIMIT #{limitPlusOne}
            </script>
            """)
    List<SubmissionRow> querySubmissions(@Param("courseId") Long courseId,
                                         @Param("cursor") Long cursor,
                                         @Param("limitPlusOne") int limitPlusOne);

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM course_update_submission s
            <where>
              <if test="courseId != null">AND s.course_id = #{courseId}</if>
            </where>
            </script>
            """)
    long countSubmissions(@Param("courseId") Long courseId);

    @Insert("""
            INSERT INTO course_update_review (submission_id, reviewer_id, decision_code, reason, reviewed_at)
            VALUES (#{submissionId}, #{reviewerId}, #{decisionCode}, #{reason}, #{reviewedAt})
            """)
    int insertSubmissionReview(@Param("submissionId") long submissionId,
                               @Param("reviewerId") long reviewerId,
                               @Param("decisionCode") String decisionCode,
                               @Param("reason") String reason,
                               @Param("reviewedAt") LocalDateTime reviewedAt);

    record ProgramRow(long id, String programCode, String programName, String directionName) {}

    record SchemeRow(long id, long programId, String programCode, String programName,
                     String directionName, String schemeName, String schemeVersion) {}

    record CourseRow(long id, String courseCode, String courseName, Long currentRevisionId, String stateCode) {}

    record RevisionRow(long id, long courseId, Long sourceSubmissionId, int revisionNo, String content, LocalDateTime effectiveAt) {}

    record KnowledgePointRow(long id, long courseRevisionId, String pointName, String content) {}

    record SubmissionRow(
            long id,
            long courseId,
            String courseCode,
            String courseName,
            Long previousSubmissionId,
            long submitterId,
            String proposalContent,
            LocalDateTime submittedAt,
            Long reviewerId,
            String decisionCode,
            String reason,
            LocalDateTime reviewedAt
    ) {}

    class NewSchemeRow {
        private Long id;
        private final long programId;
        private final String schemeName;
        private final byte[] schemeVersionBytes;

        public NewSchemeRow(long programId, String schemeName, byte[] schemeVersionBytes) {
            this.programId = programId;
            this.schemeName = schemeName;
            this.schemeVersionBytes = schemeVersionBytes;
        }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getProgramId() { return programId; }
        public String getSchemeName() { return schemeName; }
        public byte[] getSchemeVersionBytes() { return schemeVersionBytes; }
    }

    class NewRevisionRow {
        private Long id;
        private final long courseId;
        private final Long sourceSubmissionId;
        private final int revisionNo;
        private final String content;
        private final LocalDateTime effectiveAt;

        public NewRevisionRow(long courseId, Long sourceSubmissionId, int revisionNo, String content, LocalDateTime effectiveAt) {
            this.courseId = courseId;
            this.sourceSubmissionId = sourceSubmissionId;
            this.revisionNo = revisionNo;
            this.content = content;
            this.effectiveAt = effectiveAt;
        }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getCourseId() { return courseId; }
        public Long getSourceSubmissionId() { return sourceSubmissionId; }
        public int getRevisionNo() { return revisionNo; }
        public String getContent() { return content; }
        public LocalDateTime getEffectiveAt() { return effectiveAt; }
    }

    class NewKnowledgePointRow {
        private Long id;
        private final long courseRevisionId;
        private final String pointName;
        private final String content;

        public NewKnowledgePointRow(long courseRevisionId, String pointName, String content) {
            this.courseRevisionId = courseRevisionId;
            this.pointName = pointName;
            this.content = content;
        }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getCourseRevisionId() { return courseRevisionId; }
        public String getPointName() { return pointName; }
        public String getContent() { return content; }
    }

    class NewSubmissionRow {
        private Long id;
        private final long courseId;
        private final Long previousSubmissionId;
        private final long submitterId;
        private final String proposalContent;
        private final LocalDateTime submittedAt;

        public NewSubmissionRow(long courseId, Long previousSubmissionId, long submitterId,
                                String proposalContent, LocalDateTime submittedAt) {
            this.courseId = courseId;
            this.previousSubmissionId = previousSubmissionId;
            this.submitterId = submitterId;
            this.proposalContent = proposalContent;
            this.submittedAt = submittedAt;
        }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getCourseId() { return courseId; }
        public Long getPreviousSubmissionId() { return previousSubmissionId; }
        public long getSubmitterId() { return submitterId; }
        public String getProposalContent() { return proposalContent; }
        public LocalDateTime getSubmittedAt() { return submittedAt; }
    }
}
