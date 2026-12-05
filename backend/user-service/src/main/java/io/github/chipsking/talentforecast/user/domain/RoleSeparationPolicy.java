package io.github.chipsking.talentforecast.user.domain;

import org.springframework.http.HttpStatus;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 三员分立（系统管理员、安全管理员、审计员互斥）与审计员只读边界策略。
 */
// Implements: REQ-11, AC-11
public final class RoleSeparationPolicy {

    private static final Set<String> THREE_ADMIN_ROLES = Set.of("SYSTEM_ADMIN", "SECURITY_ADMIN", "AUDITOR");
    private static final Set<String> AUDITOR_ALLOWED_PERMISSIONS = Set.of("audit:read", "audit:export");

    private RoleSeparationPolicy() {
    }

    public static void validateRoleAssignment(Collection<String> roleCodes) {
        if (roleCodes == null || roleCodes.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_ROLE_ASSIGNMENT", "至少须指定一个有效角色");
        }
        Set<String> distinct = new LinkedHashSet<>(roleCodes);
        long threeRoleCount = distinct.stream().filter(THREE_ADMIN_ROLES::contains).count();
        if (threeRoleCount > 1) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "THREE_ROLE_SEPARATION_VIOLATION",
                    "系统管理员、安全管理员、审计员实行三员分立互斥，不能兼任"
            );
        }
        if (distinct.contains("AUDITOR") && distinct.size() > 1) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "AUDITOR_ROLE_EXCLUSIVE",
                    "审计员必须独立授权，禁止与其他角色兼任"
            );
        }
    }

    public static void validateAccessPolicyUpdate(String roleCode, Collection<String> permissionCodes) {
        if ("AUDITOR".equals(roleCode) && permissionCodes != null) {
            for (String perm : permissionCodes) {
                if (!AUDITOR_ALLOWED_PERMISSIONS.contains(perm)) {
                    throw new ApiException(
                            HttpStatus.CONFLICT,
                            "AUDITOR_READ_ONLY_POLICY",
                            "审计员仅允许拥有只读审计与导出权限，禁止授予写入权限: " + perm
                    );
                }
            }
        }
    }
}
