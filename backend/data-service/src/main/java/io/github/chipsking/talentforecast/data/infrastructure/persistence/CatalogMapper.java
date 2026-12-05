package io.github.chipsking.talentforecast.data.infrastructure.persistence;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface CatalogMapper {

    @Select("""
            SELECT id,
                   parent_id AS parentId,
                   CAST(region_code AS CHAR CHARACTER SET utf8mb4) AS regionCode,
                   region_name AS regionName,
                   region_level AS regionLevel
            FROM region
            ORDER BY id
            """)
    List<RegionRow> findAllRegions();

    @Select("""
            SELECT id,
                   parent_id AS parentId,
                   CAST(region_code AS CHAR CHARACTER SET utf8mb4) AS regionCode,
                   region_name AS regionName,
                   region_level AS regionLevel
            FROM region
            WHERE id = #{id}
            LIMIT 1
            """)
    RegionRow findRegionById(@Param("id") long id);

    @Select("""
            SELECT id,
                   parent_id AS parentId,
                   CAST(region_code AS CHAR CHARACTER SET utf8mb4) AS regionCode,
                   region_name AS regionName,
                   region_level AS regionLevel
            FROM region
            WHERE region_code = #{codeBytes}
            LIMIT 1
            """)
    RegionRow findRegionByCode(@Param("codeBytes") byte[] codeBytes);

    @Insert("""
            INSERT INTO region (parent_id, region_code, region_name, region_level)
            VALUES (#{row.parentId}, #{row.regionCodeBytes}, #{row.regionName}, #{row.regionLevel})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertRegion(@Param("row") NewRegionRow row);

    @Select("""
            <script>
            SELECT id,
                   enterprise_name AS enterpriseName,
                   CAST(identity_type AS CHAR CHARACTER SET utf8mb4) AS identityType,
                   CAST(identity_value AS CHAR CHARACTER SET utf8mb4) AS identityValue,
                   identity_basis AS identityBasis,
                   verified_by_user_id AS verifiedByUserId,
                   industry_code AS industryCode,
                   state_code AS stateCode
            FROM enterprise
            <where>
              <if test="cursor != null">AND id &lt; #{cursor}</if>
            </where>
            ORDER BY id DESC
            LIMIT #{limitPlusOne}
            </script>
            """)
    List<EnterpriseRow> findEnterprisesPage(@Param("cursor") Long cursor, @Param("limitPlusOne") int limitPlusOne);

    @Select("SELECT COUNT(*) FROM enterprise")
    long countEnterprises();

    @Insert("""
            INSERT INTO enterprise (enterprise_name, identity_type, identity_value, identity_basis, verified_by_user_id, industry_code, state_code)
            VALUES (#{row.enterpriseName}, #{row.identityTypeBytes}, #{row.identityValueBytes}, #{row.identityBasis}, #{row.verifiedByUserId}, #{row.industryCode}, #{row.stateCode})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertEnterprise(@Param("row") NewEnterpriseRow row);

    @Select("""
            <script>
            SELECT id,
                   job_name AS jobName,
                   classification_code AS classificationCode,
                   state_code AS stateCode
            FROM standard_job
            <where>
              <if test="cursor != null">AND id &lt; #{cursor}</if>
            </where>
            ORDER BY id DESC
            LIMIT #{limitPlusOne}
            </script>
            """)
    List<StandardJobRow> findStandardJobsPage(@Param("cursor") Long cursor, @Param("limitPlusOne") int limitPlusOne);

    @Select("SELECT COUNT(*) FROM standard_job")
    long countStandardJobs();

    @Insert("""
            INSERT INTO standard_job (job_name, classification_code, state_code)
            VALUES (#{row.jobName}, #{row.classificationCode}, #{row.stateCode})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertStandardJob(@Param("row") NewStandardJobRow row);

    @Select("""
            SELECT id,
                   CAST(source_key AS CHAR CHARACTER SET utf8mb4) AS sourceKey,
                   source_name AS sourceName,
                   channel,
                   origin_ref AS originRef,
                   compliance_basis AS complianceBasis,
                   state_code AS stateCode
            FROM data_source
            ORDER BY id DESC
            """)
    List<DataSourceRow> findAllDataSources();

    @Select("""
            SELECT id,
                   CAST(source_key AS CHAR CHARACTER SET utf8mb4) AS sourceKey,
                   source_name AS sourceName,
                   channel,
                   origin_ref AS originRef,
                   compliance_basis AS complianceBasis,
                   state_code AS stateCode
            FROM data_source
            WHERE id = #{id}
            LIMIT 1
            """)
    DataSourceRow findDataSourceById(@Param("id") long id);

    @Insert("""
            INSERT INTO data_source (source_key, source_name, channel, origin_ref, compliance_basis, state_code)
            VALUES (#{row.sourceKeyBytes}, #{row.sourceName}, #{row.channel}, #{row.originRef}, #{row.complianceBasis}, #{row.stateCode})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertDataSource(@Param("row") NewDataSourceRow row);

    @Select("""
            SELECT id,
                   source_id AS sourceId,
                   method_code AS methodCode,
                   schedule_ref AS scheduleRef,
                   incremental_cursor AS incrementalCursor,
                   state_code AS stateCode
            FROM ingestion_task
            ORDER BY id DESC
            """)
    List<IngestionTaskRow> findAllIngestionTasks();

    @Select("""
            SELECT id,
                   source_id AS sourceId,
                   method_code AS methodCode,
                   schedule_ref AS scheduleRef,
                   incremental_cursor AS incrementalCursor,
                   state_code AS stateCode
            FROM ingestion_task
            WHERE id = #{id}
            LIMIT 1
            """)
    IngestionTaskRow findIngestionTaskById(@Param("id") long id);

    @Insert("""
            INSERT INTO ingestion_task (source_id, method_code, schedule_ref, incremental_cursor, state_code)
            VALUES (#{row.sourceId}, #{row.methodCode}, #{row.scheduleRef}, #{row.incrementalCursor}, #{row.stateCode})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertIngestionTask(@Param("row") NewIngestionTaskRow row);

    @Update("""
            UPDATE ingestion_task
            SET source_id = #{sourceId},
                method_code = #{methodCode},
                schedule_ref = #{scheduleRef},
                incremental_cursor = #{incrementalCursor},
                state_code = #{stateCode}
            WHERE id = #{id}
            """)
    int updateIngestionTask(@Param("id") long id,
                            @Param("sourceId") long sourceId,
                            @Param("methodCode") String methodCode,
                            @Param("scheduleRef") String scheduleRef,
                            @Param("incrementalCursor") String incrementalCursor,
                            @Param("stateCode") String stateCode);

    record RegionRow(long id, Long parentId, String regionCode, String regionName, String regionLevel) {}
    record EnterpriseRow(long id, String enterpriseName, String identityType, String identityValue,
                         String identityBasis, Long verifiedByUserId, String industryCode, String stateCode) {}
    record StandardJobRow(long id, String jobName, String classificationCode, String stateCode) {}
    record DataSourceRow(long id, String sourceKey, String sourceName, String channel,
                         String originRef, String complianceBasis, String stateCode) {}
    record IngestionTaskRow(long id, long sourceId, String methodCode, String scheduleRef,
                            String incrementalCursor, String stateCode) {}

    class NewRegionRow {
        private Long id;
        private final Long parentId;
        private final byte[] regionCodeBytes;
        private final String regionName;
        private final String regionLevel;

        public NewRegionRow(Long parentId, byte[] regionCodeBytes, String regionName, String regionLevel) {
            this.parentId = parentId;
            this.regionCodeBytes = regionCodeBytes;
            this.regionName = regionName;
            this.regionLevel = regionLevel;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public Long getParentId() { return parentId; }
        public byte[] getRegionCodeBytes() { return regionCodeBytes; }
        public String getRegionName() { return regionName; }
        public String getRegionLevel() { return regionLevel; }
    }

    class NewEnterpriseRow {
        private Long id;
        private final String enterpriseName;
        private final byte[] identityTypeBytes;
        private final byte[] identityValueBytes;
        private final String identityBasis;
        private final Long verifiedByUserId;
        private final String industryCode;
        private final String stateCode;

        public NewEnterpriseRow(String enterpriseName, byte[] identityTypeBytes, byte[] identityValueBytes,
                                String identityBasis, Long verifiedByUserId, String industryCode, String stateCode) {
            this.enterpriseName = enterpriseName;
            this.identityTypeBytes = identityTypeBytes;
            this.identityValueBytes = identityValueBytes;
            this.identityBasis = identityBasis;
            this.verifiedByUserId = verifiedByUserId;
            this.industryCode = industryCode;
            this.stateCode = stateCode;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getEnterpriseName() { return enterpriseName; }
        public byte[] getIdentityTypeBytes() { return identityTypeBytes; }
        public byte[] getIdentityValueBytes() { return identityValueBytes; }
        public String getIdentityBasis() { return identityBasis; }
        public Long getVerifiedByUserId() { return verifiedByUserId; }
        public String getIndustryCode() { return industryCode; }
        public String getStateCode() { return stateCode; }
    }

    class NewStandardJobRow {
        private Long id;
        private final String jobName;
        private final String classificationCode;
        private final String stateCode;

        public NewStandardJobRow(String jobName, String classificationCode, String stateCode) {
            this.jobName = jobName;
            this.classificationCode = classificationCode;
            this.stateCode = stateCode;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getJobName() { return jobName; }
        public String getClassificationCode() { return classificationCode; }
        public String getStateCode() { return stateCode; }
    }

    class NewDataSourceRow {
        private Long id;
        private final byte[] sourceKeyBytes;
        private final String sourceName;
        private final String channel;
        private final String originRef;
        private final String complianceBasis;
        private final String stateCode;

        public NewDataSourceRow(byte[] sourceKeyBytes, String sourceName, String channel,
                                String originRef, String complianceBasis, String stateCode) {
            this.sourceKeyBytes = sourceKeyBytes;
            this.sourceName = sourceName;
            this.channel = channel;
            this.originRef = originRef;
            this.complianceBasis = complianceBasis;
            this.stateCode = stateCode;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public byte[] getSourceKeyBytes() { return sourceKeyBytes; }
        public String getSourceName() { return sourceName; }
        public String getChannel() { return channel; }
        public String getOriginRef() { return originRef; }
        public String getComplianceBasis() { return complianceBasis; }
        public String getStateCode() { return stateCode; }
    }

    class NewIngestionTaskRow {
        private Long id;
        private final long sourceId;
        private final String methodCode;
        private final String scheduleRef;
        private final String incrementalCursor;
        private final String stateCode;

        public NewIngestionTaskRow(long sourceId, String methodCode, String scheduleRef,
                                   String incrementalCursor, String stateCode) {
            this.sourceId = sourceId;
            this.methodCode = methodCode;
            this.scheduleRef = scheduleRef;
            this.incrementalCursor = incrementalCursor;
            this.stateCode = stateCode;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getSourceId() { return sourceId; }
        public String getMethodCode() { return methodCode; }
        public String getScheduleRef() { return scheduleRef; }
        public String getIncrementalCursor() { return incrementalCursor; }
        public String getStateCode() { return stateCode; }
    }
}
