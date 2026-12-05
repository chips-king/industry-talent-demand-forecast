package io.github.chipsking.talentforecast.ai.infrastructure.persistence;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface ModelConfigMapper {

    @Select("SELECT id, CAST(capability_code AS CHAR CHARACTER SET utf8mb4) AS capabilityCode, capability_name AS capabilityName " +
            "FROM ai_capability WHERE capability_code = #{capabilityCodeBytes} LIMIT 1")
    CapabilityRow findCapabilityByCode(@Param("capabilityCodeBytes") byte[] capabilityCodeBytes);

    @Select("""
            <script>
            SELECT m.id,
                   m.capability_id AS capabilityId,
                   CAST(c.capability_code AS CHAR CHARACTER SET utf8mb4) AS capabilityCode,
                   c.capability_name AS capabilityName,
                   CAST(m.model_key AS CHAR CHARACTER SET utf8mb4) AS modelKey,
                   CAST(m.version_key AS CHAR CHARACTER SET utf8mb4) AS versionKey,
                   m.config_ref AS configRef,
                   m.state_code AS stateCode,
                   m.api_key_ciphertext AS apiKeyCiphertext,
                   m.api_key_masked AS apiKeyMasked
            FROM model_config_version m
            JOIN ai_capability c ON m.capability_id = c.id
            <where>
                <if test="capabilityCodeBytes != null"> AND c.capability_code = #{capabilityCodeBytes} </if>
            </where>
            ORDER BY m.id DESC
            </script>
            """)
    List<ModelConfigRow> listModelConfigs(@Param("capabilityCodeBytes") byte[] capabilityCodeBytes);

    @Select("""
            SELECT m.id,
                   m.capability_id AS capabilityId,
                   CAST(c.capability_code AS CHAR CHARACTER SET utf8mb4) AS capabilityCode,
                   c.capability_name AS capabilityName,
                   CAST(m.model_key AS CHAR CHARACTER SET utf8mb4) AS modelKey,
                   CAST(m.version_key AS CHAR CHARACTER SET utf8mb4) AS versionKey,
                   m.config_ref AS configRef,
                   m.state_code AS stateCode,
                   m.api_key_ciphertext AS apiKeyCiphertext,
                   m.api_key_masked AS apiKeyMasked
            FROM model_config_version m
            JOIN ai_capability c ON m.capability_id = c.id
            WHERE m.id = #{id}
            LIMIT 1
            """)
    ModelConfigRow findModelConfigById(@Param("id") long id);

    @Insert("""
            INSERT INTO model_config_version (capability_id, model_key, version_key, config_ref, state_code, api_key_ciphertext, api_key_masked)
            VALUES (#{row.capabilityId}, #{row.modelKeyBytes}, #{row.versionKeyBytes}, #{row.configRef}, #{row.stateCode}, #{row.apiKeyCiphertext}, #{row.apiKeyMasked})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertModelConfig(@Param("row") NewModelConfigRow row);

    @Update("""
            UPDATE model_config_version
            SET config_ref = #{configRef},
                state_code = #{stateCode},
                api_key_ciphertext = #{apiKeyCiphertext},
                api_key_masked = #{apiKeyMasked}
            WHERE id = #{id}
            """)
    int updateModelConfig(@Param("id") long id,
                          @Param("configRef") String configRef,
                          @Param("stateCode") String stateCode,
                          @Param("apiKeyCiphertext") String apiKeyCiphertext,
                          @Param("apiKeyMasked") String apiKeyMasked);

    record CapabilityRow(long id, String capabilityCode, String capabilityName) {}

    record ModelConfigRow(long id, long capabilityId, String capabilityCode, String capabilityName,
                          String modelKey, String versionKey, String configRef, String stateCode,
                          String apiKeyCiphertext, String apiKeyMasked) {}

    class NewModelConfigRow {
        private Long id;
        private final long capabilityId;
        private final byte[] modelKeyBytes;
        private final byte[] versionKeyBytes;
        private final String configRef;
        private final String stateCode;
        private final String apiKeyCiphertext;
        private final String apiKeyMasked;

        public NewModelConfigRow(long capabilityId, byte[] modelKeyBytes, byte[] versionKeyBytes,
                                 String configRef, String stateCode,
                                 String apiKeyCiphertext, String apiKeyMasked) {
            this.capabilityId = capabilityId;
            this.modelKeyBytes = modelKeyBytes;
            this.versionKeyBytes = versionKeyBytes;
            this.configRef = configRef;
            this.stateCode = stateCode;
            this.apiKeyCiphertext = apiKeyCiphertext;
            this.apiKeyMasked = apiKeyMasked;
        }
        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public long getCapabilityId() { return capabilityId; }
        public byte[] getModelKeyBytes() { return modelKeyBytes; }
        public byte[] getVersionKeyBytes() { return versionKeyBytes; }
        public String getConfigRef() { return configRef; }
        public String getStateCode() { return stateCode; }
        public String getApiKeyCiphertext() { return apiKeyCiphertext; }
        public String getApiKeyMasked() { return apiKeyMasked; }
    }
}
