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
public interface UserMapper {

    @Select("""
            SELECT id,
                   CAST(account_key AS CHAR CHARACTER SET utf8mb4) AS accountKey,
                   display_name AS displayName,
                   state_code AS stateCode,
                   password_hash AS passwordHash,
                   credential_version AS credentialVersion
            FROM user_account
            WHERE account_key = #{accountKeyBytes}
            LIMIT 1
            """)
    UserAccountRow findByAccountKeyBytes(@Param("accountKeyBytes") byte[] accountKeyBytes);

    @Select("""
            SELECT id,
                   CAST(account_key AS CHAR CHARACTER SET utf8mb4) AS accountKey,
                   display_name AS displayName,
                   state_code AS stateCode,
                   password_hash AS passwordHash,
                   credential_version AS credentialVersion
            FROM user_account
            WHERE id = #{userId}
            LIMIT 1
            """)
    UserAccountRow findById(@Param("userId") long userId);

    @Select("""
            SELECT CAST(r.role_code AS CHAR CHARACTER SET utf8mb4)
            FROM user_role ur
            JOIN role r ON ur.role_id = r.id
            WHERE ur.user_id = #{userId} AND ur.revoked_at IS NULL
            ORDER BY r.id
            """)
    List<String> findActiveRoleCodesByUserId(@Param("userId") long userId);

    @Select("""
            SELECT DISTINCT CAST(rp.permission_code AS CHAR CHARACTER SET utf8mb4) AS permCode
            FROM user_role ur
            JOIN role_permission rp ON ur.role_id = rp.role_id
            WHERE ur.user_id = #{userId} AND ur.revoked_at IS NULL
            ORDER BY permCode
            """)
    List<String> findActivePermissionsByUserId(@Param("userId") long userId);

    @Select("""
            SELECT DISTINCT rds.scope_type AS scopeType,
                   CAST(rds.scope_key AS CHAR CHARACTER SET utf8mb4) AS scopeKey
            FROM user_role ur
            JOIN role_data_scope rds ON ur.role_id = rds.role_id
            WHERE ur.user_id = #{userId} AND ur.revoked_at IS NULL
            ORDER BY rds.scope_type, scopeKey
            """)
    List<RoleScopeRow> findActiveDataScopesByUserId(@Param("userId") long userId);

    @Insert("""
            INSERT INTO user_account (account_key, display_name, state_code, password_hash, credential_version)
            VALUES (#{row.accountKeyBytes}, #{row.displayName}, #{row.stateCode}, #{row.passwordHash}, #{row.credentialVersion})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "row.id")
    int insertUser(@Param("row") NewUserRow row);

    @Update("""
            UPDATE user_account
            SET password_hash = #{passwordHash},
                credential_version = credential_version + 1
            WHERE id = #{userId}
            """)
    int updatePasswordAndIncrementVersion(@Param("userId") long userId, @Param("passwordHash") String passwordHash);

    @Insert("""
            INSERT INTO audit_event (actor_id, event_type, target_ref, result_code, occurred_at, detail, source_service, source_event_id)
            VALUES (#{actorId}, #{eventType}, #{targetRef}, #{resultCode}, #{occurredAt}, #{detail}, NULL, NULL)
            """)
    int insertLocalAuditEvent(@Param("actorId") Long actorId,
                              @Param("eventType") String eventType,
                              @Param("targetRef") String targetRef,
                              @Param("resultCode") String resultCode,
                              @Param("occurredAt") LocalDateTime occurredAt,
                              @Param("detail") String detail);

    @Select("SELECT id FROM role WHERE role_code = #{roleCodeBytes} LIMIT 1")
    Long findRoleIdByCodeBytes(@Param("roleCodeBytes") byte[] roleCodeBytes);

    @Insert("""
            INSERT INTO user_role (user_id, role_id, granted_at, revoked_at)
            VALUES (#{userId}, #{roleId}, #{grantedAt}, NULL)
            """)
    int insertUserRole(@Param("userId") long userId,
                       @Param("roleId") long roleId,
                       @Param("grantedAt") LocalDateTime grantedAt);

    record UserAccountRow(
            long id,
            String accountKey,
            String displayName,
            String stateCode,
            String passwordHash,
            long credentialVersion
    ) {
    }

    record RoleScopeRow(
            String scopeType,
            String scopeKey
    ) {
    }

    class NewUserRow {
        private Long id;
        private final byte[] accountKeyBytes;
        private final String displayName;
        private final String stateCode;
        private final String passwordHash;
        private final long credentialVersion;

        public NewUserRow(byte[] accountKeyBytes, String displayName, String stateCode, String passwordHash, long credentialVersion) {
            this.accountKeyBytes = accountKeyBytes;
            this.displayName = displayName;
            this.stateCode = stateCode;
            this.passwordHash = passwordHash;
            this.credentialVersion = credentialVersion;
        }

        public Long getId() {
            return id;
        }

        public void setId(Long id) {
            this.id = id;
        }

        public byte[] getAccountKeyBytes() {
            return accountKeyBytes;
        }

        public String getDisplayName() {
            return displayName;
        }

        public String getStateCode() {
            return stateCode;
        }

        public String getPasswordHash() {
            return passwordHash;
        }

        public long getCredentialVersion() {
            return credentialVersion;
        }
    }
}
