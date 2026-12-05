package io.github.chipsking.talentforecast.user.infrastructure.persistence;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AdminAuditMapper {

    @Select("""
            <script>
            SELECT id,
                   CAST(account_key AS CHAR CHARACTER SET utf8mb4) AS accountKey,
                   display_name AS displayName,
                   state_code AS stateCode,
                   credential_version AS credentialVersion
            FROM user_account
            <where>
              <if test="cursor != null">AND id &lt; #{cursor}</if>
              <if test="stateCode != null">AND state_code = #{stateCode}</if>
            </where>
            ORDER BY id DESC
            LIMIT #{limitPlusOne}
            </script>
            """)
    List<UserSummaryRow> findUsersPage(@Param("cursor") Long cursor,
                                       @Param("stateCode") String stateCode,
                                       @Param("limitPlusOne") int limitPlusOne);

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM user_account
            <where>
              <if test="stateCode != null">AND state_code = #{stateCode}</if>
            </where>
            </script>
            """)
    long countUsers(@Param("stateCode") String stateCode);

    @Update("""
            <script>
            UPDATE user_account
            <set>
              <if test="displayName != null">display_name = #{displayName},</if>
              <if test="stateCode != null">state_code = #{stateCode},</if>
            </set>
            WHERE id = #{userId}
            </script>
            """)
    int updateUser(@Param("userId") long userId,
                   @Param("displayName") String displayName,
                   @Param("stateCode") String stateCode);

    @Select("""
            SELECT id,
                   CAST(role_code AS CHAR CHARACTER SET utf8mb4) AS roleCode,
                   role_name AS roleName
            FROM role
            ORDER BY id
            """)
    List<RoleRow> findAllRoles();

    @Select("""
            SELECT id,
                   CAST(role_code AS CHAR CHARACTER SET utf8mb4) AS roleCode,
                   role_name AS roleName
            FROM role
            WHERE id = #{roleId}
            LIMIT 1
            """)
    RoleRow findRoleById(@Param("roleId") long roleId);

    @Select("""
            <script>
            SELECT id,
                   CAST(role_code AS CHAR CHARACTER SET utf8mb4) AS roleCode,
                   role_name AS roleName
            FROM role
            WHERE id IN
            <foreach collection="roleIds" item="id" open="(" separator="," close=")">
              #{id}
            </foreach>
            ORDER BY id
            </script>
            """)
    List<RoleRow> findRolesByIds(@Param("roleIds") List<Long> roleIds);

    @Select("""
            SELECT CAST(permission_code AS CHAR CHARACTER SET utf8mb4)
            FROM role_permission
            WHERE role_id = #{roleId}
            ORDER BY permission_code
            """)
    List<String> findPermissionsByRoleId(@Param("roleId") long roleId);

    @Select("""
            SELECT scope_type AS scopeType,
                   CAST(scope_key AS CHAR CHARACTER SET utf8mb4) AS scopeKey
            FROM role_data_scope
            WHERE role_id = #{roleId}
            ORDER BY scope_type, scopeKey
            """)
    List<UserMapper.RoleScopeRow> findDataScopesByRoleId(@Param("roleId") long roleId);

    @Update("""
            UPDATE user_role
            SET revoked_at = #{revokedAt}
            WHERE user_id = #{userId} AND revoked_at IS NULL
            """)
    int revokeActiveUserRoles(@Param("userId") long userId, @Param("revokedAt") LocalDateTime revokedAt);

    @Delete("DELETE FROM role_permission WHERE role_id = #{roleId}")
    int deleteRolePermissions(@Param("roleId") long roleId);

    @Insert("INSERT INTO role_permission (role_id, permission_code) VALUES (#{roleId}, #{permCodeBytes})")
    int insertRolePermission(@Param("roleId") long roleId, @Param("permCodeBytes") byte[] permCodeBytes);

    @Delete("DELETE FROM role_data_scope WHERE role_id = #{roleId}")
    int deleteRoleDataScopes(@Param("roleId") long roleId);

    @Insert("INSERT INTO role_data_scope (role_id, scope_type, scope_key) VALUES (#{roleId}, #{scopeType}, #{scopeKeyBytes})")
    int insertRoleDataScope(@Param("roleId") long roleId,
                            @Param("scopeType") String scopeType,
                            @Param("scopeKeyBytes") byte[] scopeKeyBytes);

    @Select("""
            SELECT DISTINCT user_id
            FROM user_role
            WHERE role_id = #{roleId} AND revoked_at IS NULL
            """)
    List<Long> findActiveUserIdsByRoleId(@Param("roleId") long roleId);

    @Select("""
            SELECT id,
                   CAST(config_key AS CHAR CHARACTER SET utf8mb4) AS configKey,
                   config_value AS configValue,
                   description,
                   updated_by AS updatedBy,
                   updated_at AS updatedAt
            FROM system_config
            ORDER BY id
            """)
    List<SystemConfigRow> findAllSystemConfigs();

    @Select("""
            SELECT id,
                   CAST(config_key AS CHAR CHARACTER SET utf8mb4) AS configKey,
                   config_value AS configValue,
                   description,
                   updated_by AS updatedBy,
                   updated_at AS updatedAt
            FROM system_config
            WHERE config_key = #{keyBytes}
            LIMIT 1
            """)
    SystemConfigRow findSystemConfigByKey(@Param("keyBytes") byte[] keyBytes);

    @Update("""
            <script>
            UPDATE system_config
            SET config_value = #{configValue},
                <if test="description != null">description = #{description},</if>
                updated_by = #{updatedBy},
                updated_at = #{updatedAt}
            WHERE config_key = #{keyBytes}
            </script>
            """)
    int updateSystemConfig(@Param("keyBytes") byte[] keyBytes,
                           @Param("configValue") String configValue,
                           @Param("description") String description,
                           @Param("updatedBy") Long updatedBy,
                           @Param("updatedAt") LocalDateTime updatedAt);

    @Select("""
            <script>
            SELECT id,
                   actor_id AS actorId,
                   event_type AS eventType,
                   target_ref AS targetRef,
                   result_code AS resultCode,
                   occurred_at AS occurredAt,
                   detail,
                   CAST(source_service AS CHAR CHARACTER SET utf8mb4) AS sourceService,
                   source_event_id AS sourceEventIdBytes
            FROM audit_event
            <where>
              <if test="actorId != null">AND actor_id = #{actorId}</if>
              <if test="eventType != null">AND event_type = #{eventType}</if>
              <if test="from != null">AND occurred_at &gt;= #{from}</if>
              <if test="to != null">AND occurred_at &lt;= #{to}</if>
              <if test="cursor != null">AND id &lt; #{cursor}</if>
            </where>
            ORDER BY id DESC
            LIMIT #{limitPlusOne}
            </script>
            """)
    List<AuditEventRow> queryAuditEvents(@Param("actorId") Long actorId,
                                         @Param("eventType") String eventType,
                                         @Param("from") LocalDateTime from,
                                         @Param("to") LocalDateTime to,
                                         @Param("cursor") Long cursor,
                                         @Param("limitPlusOne") int limitPlusOne);

    @Select("""
            <script>
            SELECT COUNT(*)
            FROM audit_event
            <where>
              <if test="actorId != null">AND actor_id = #{actorId}</if>
              <if test="eventType != null">AND event_type = #{eventType}</if>
              <if test="from != null">AND occurred_at &gt;= #{from}</if>
              <if test="to != null">AND occurred_at &lt;= #{to}</if>
            </where>
            </script>
            """)
    long countAuditEvents(@Param("actorId") Long actorId,
                          @Param("eventType") String eventType,
                          @Param("from") LocalDateTime from,
                          @Param("to") LocalDateTime to);

    @Insert("""
            INSERT INTO audit_event (actor_id, event_type, target_ref, result_code, occurred_at, detail, source_service, source_event_id)
            VALUES (#{actorId}, #{eventType}, #{targetRef}, #{resultCode}, #{occurredAt}, #{detail}, #{sourceServiceBytes}, #{sourceEventIdBytes})
            """)
    int insertCrossServiceAuditEvent(@Param("actorId") Long actorId,
                                     @Param("eventType") String eventType,
                                     @Param("targetRef") String targetRef,
                                     @Param("resultCode") String resultCode,
                                     @Param("occurredAt") LocalDateTime occurredAt,
                                     @Param("detail") String detail,
                                     @Param("sourceServiceBytes") byte[] sourceServiceBytes,
                                     @Param("sourceEventIdBytes") byte[] sourceEventIdBytes);

    record UserSummaryRow(
            long id,
            String accountKey,
            String displayName,
            String stateCode,
            long credentialVersion
    ) {
    }

    record RoleRow(
            long id,
            String roleCode,
            String roleName
    ) {
    }

    record SystemConfigRow(
            long id,
            String configKey,
            String configValue,
            String description,
            Long updatedBy,
            LocalDateTime updatedAt
    ) {
    }

    record AuditEventRow(
            long id,
            Long actorId,
            String eventType,
            String targetRef,
            String resultCode,
            LocalDateTime occurredAt,
            String detail,
            String sourceService,
            byte[] sourceEventIdBytes
    ) {
    }
}
