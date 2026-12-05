package io.github.chipsking.talentforecast.curriculum.infrastructure.persistence;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface PracticeProjectMapper {

    @Select("""
            SELECT id
            FROM program
            WHERE id = #{id}
            LIMIT 1
            """)
    Long findProgramId(@Param("id") long id);

    @Select("""
            SELECT id,
                   CAST(stage_code AS CHAR CHARACTER SET utf8mb4) AS stageCode,
                   stage_name AS stageName
            FROM engineering_stage
            WHERE stage_code = #{stageCodeBytes}
            LIMIT 1
            """)
    StageRow findStageByCode(@Param("stageCodeBytes") byte[] stageCodeBytes);

    @Insert("""
            INSERT INTO practice_project (program_id, project_name, case_content, state_code)
            VALUES (#{programId}, #{projectName}, #{caseContent}, 'ACTIVE')
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertProject(NewProjectRow row);

    @Insert("""
            INSERT INTO project_stage (project_id, stage_id)
            VALUES (#{projectId}, #{stageId})
            """)
    int insertProjectStage(@Param("projectId") long projectId, @Param("stageId") long stageId);

    @Insert("""
            INSERT INTO practice_resource (project_id, resource_name, resource_ref, state_code)
            VALUES (#{projectId}, #{resourceName}, #{resourceRef}, 'AVAILABLE')
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertResource(NewResourceRow row);

    @Select("""
            SELECT pp.id,
                   pp.program_id AS programId,
                   CAST(p.program_code AS CHAR CHARACTER SET utf8mb4) AS programCode,
                   p.program_name AS programName,
                   pp.project_name AS projectName,
                   pp.case_content AS caseContent,
                   pp.state_code AS stateCode
            FROM practice_project pp
            JOIN program p ON p.id = pp.program_id
            WHERE pp.id = #{id}
            LIMIT 1
            """)
    ProjectRow findProjectById(@Param("id") long id);

    @Select("""
            <script>
            SELECT pp.id,
                   pp.program_id AS programId,
                   CAST(p.program_code AS CHAR CHARACTER SET utf8mb4) AS programCode,
                   p.program_name AS programName,
                   pp.project_name AS projectName,
                   pp.case_content AS caseContent,
                   pp.state_code AS stateCode
            FROM practice_project pp
            JOIN program p ON p.id = pp.program_id
            <where>
              <if test="programId != null">AND pp.program_id = #{programId}</if>
              <if test="stageCodeBytes != null">
                AND EXISTS (
                  SELECT 1 FROM project_stage ps
                  JOIN engineering_stage es ON es.id = ps.stage_id
                  WHERE ps.project_id = pp.id AND es.stage_code = #{stageCodeBytes}
                )
              </if>
              <if test="cursor != null">AND pp.id &lt; #{cursor}</if>
            </where>
            ORDER BY pp.id DESC
            LIMIT #{limitPlusOne}
            </script>
            """)
    List<ProjectRow> queryProjects(@Param("programId") Long programId,
                                   @Param("stageCodeBytes") byte[] stageCodeBytes,
                                   @Param("cursor") Long cursor,
                                   @Param("limitPlusOne") int limitPlusOne);

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM practice_project pp
            <where>
              <if test="programId != null">AND pp.program_id = #{programId}</if>
              <if test="stageCodeBytes != null">
                AND EXISTS (
                  SELECT 1 FROM project_stage ps
                  JOIN engineering_stage es ON es.id = ps.stage_id
                  WHERE ps.project_id = pp.id AND es.stage_code = #{stageCodeBytes}
                )
              </if>
            </where>
            </script>
            """)
    long countProjects(@Param("programId") Long programId, @Param("stageCodeBytes") byte[] stageCodeBytes);

    @Select("""
            SELECT CAST(es.stage_code AS CHAR CHARACTER SET utf8mb4) AS stageCode
            FROM project_stage ps
            JOIN engineering_stage es ON es.id = ps.stage_id
            WHERE ps.project_id = #{projectId}
            ORDER BY es.id ASC
            """)
    List<String> findStageCodesByProjectId(@Param("projectId") long projectId);

    @Select("""
            SELECT id,
                   project_id AS projectId,
                   resource_name AS resourceName,
                   resource_ref AS resourceRef,
                   state_code AS stateCode
            FROM practice_resource
            WHERE project_id = #{projectId}
            ORDER BY id ASC
            """)
    List<ResourceRow> findResourcesByProjectId(@Param("projectId") long projectId);

    @Select("""
            SELECT id,
                   project_id AS projectId,
                   resource_name AS resourceName,
                   resource_ref AS resourceRef,
                   state_code AS stateCode
            FROM practice_resource
            WHERE id = #{resourceId}
            LIMIT 1
            """)
    ResourceRow findResourceById(@Param("resourceId") long resourceId);

    @Select("""
            <script>
            SELECT CAST(es.stage_code AS CHAR CHARACTER SET utf8mb4) AS stageCode,
                   es.stage_name AS stageName,
                   COUNT(DISTINCT CASE
                       WHEN pp.state_code = 'ACTIVE'
                       <if test="programId != null">AND pp.program_id = #{programId}</if>
                       THEN ps.project_id END) AS projectCount
            FROM engineering_stage es
            LEFT JOIN project_stage ps ON ps.stage_id = es.id
            LEFT JOIN practice_project pp ON pp.id = ps.project_id
            GROUP BY es.id, es.stage_code, es.stage_name
            ORDER BY es.id ASC
            </script>
            """)
    List<StageCoverageRow> queryStageCoverage(@Param("programId") Long programId);

    record StageRow(long id, String stageCode, String stageName) {}

    record ProjectRow(long id, long programId, String programCode, String programName,
                      String projectName, String caseContent, String stateCode) {}

    record ResourceRow(long id, long projectId, String resourceName, String resourceRef, String stateCode) {}

    record StageCoverageRow(String stageCode, String stageName, long projectCount) {}

    class NewProjectRow {
        private Long id;
        private final long programId;
        private final String projectName;
        private final String caseContent;

        public NewProjectRow(long programId, String projectName, String caseContent) {
            this.programId = programId;
            this.projectName = projectName;
            this.caseContent = caseContent;
        }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getProgramId() { return programId; }
        public String getProjectName() { return projectName; }
        public String getCaseContent() { return caseContent; }
    }

    class NewResourceRow {
        private Long id;
        private final long projectId;
        private final String resourceName;
        private final String resourceRef;

        public NewResourceRow(long projectId, String resourceName, String resourceRef) {
            this.projectId = projectId;
            this.resourceName = resourceName;
            this.resourceRef = resourceRef;
        }

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getProjectId() { return projectId; }
        public String getResourceName() { return resourceName; }
        public String getResourceRef() { return resourceRef; }
    }
}
