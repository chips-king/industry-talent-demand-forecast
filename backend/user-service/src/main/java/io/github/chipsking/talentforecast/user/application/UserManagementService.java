package io.github.chipsking.talentforecast.user.application;

import io.github.chipsking.talentforecast.user.domain.ApiException;
import io.github.chipsking.talentforecast.user.domain.AuthPrincipal;
import io.github.chipsking.talentforecast.user.domain.DataScopeItem;
import io.github.chipsking.talentforecast.user.domain.RoleSeparationPolicy;
import io.github.chipsking.talentforecast.user.infrastructure.persistence.AdminAuditMapper;
import io.github.chipsking.talentforecast.user.infrastructure.persistence.UserMapper;
import io.github.chipsking.talentforecast.user.infrastructure.redis.RedisSessionRepository;
import io.github.chipsking.talentforecast.user.interfaces.web.PageView;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
public class UserManagementService {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);

    private final UserMapper userMapper;
    private final AdminAuditMapper adminAuditMapper;
    private final PasswordEncoder passwordEncoder;
    private final RedisSessionRepository sessionRepository;

    public UserManagementService(UserMapper userMapper,
                                 AdminAuditMapper adminAuditMapper,
                                 PasswordEncoder passwordEncoder,
                                 RedisSessionRepository sessionRepository) {
        this.userMapper = userMapper;
        this.adminAuditMapper = adminAuditMapper;
        this.passwordEncoder = passwordEncoder;
        this.sessionRepository = sessionRepository;
    }

    public PageView<UserView> listUsers(String cursorStr, int limit, String stateCode) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        Long cursor = parseOptionalLong(cursorStr, "cursor");
        String normalizedState = normalizeOptionalBlank(stateCode);

        List<AdminAuditMapper.UserSummaryRow> rows =
                adminAuditMapper.findUsersPage(cursor, normalizedState, safeLimit + 1);
        boolean hasMore = rows.size() > safeLimit;
        List<AdminAuditMapper.UserSummaryRow> pageRows = hasMore ? rows.subList(0, safeLimit) : rows;
        String nextCursor = hasMore ? String.valueOf(pageRows.get(pageRows.size() - 1).id()) : null;

        List<UserView> items = pageRows.stream()
                .map(row -> new UserView(
                        String.valueOf(row.id()),
                        row.accountKey(),
                        row.displayName(),
                        row.stateCode(),
                        row.credentialVersion(),
                        userMapper.findActiveRoleCodesByUserId(row.id())
                ))
                .toList();
        long total = adminAuditMapper.countUsers(normalizedState);
        return new PageView<>(items, nextCursor, total);
    }

    public UserView getUser(long userId) {
        UserMapper.UserAccountRow row = userMapper.findById(userId);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户账号不存在");
        }
        return new UserView(
                String.valueOf(row.id()),
                row.accountKey(),
                row.displayName(),
                row.stateCode(),
                row.credentialVersion(),
                userMapper.findActiveRoleCodesByUserId(row.id())
        );
    }

    @Transactional
    public UserView createUser(AuthPrincipal actor,
                               String accountKey,
                               String displayName,
                               String rawPassword,
                               List<String> roleIdStrings) {
        List<Long> roleIds = parseRoleIds(roleIdStrings);
        List<AdminAuditMapper.RoleRow> targetRoles = resolveAndValidateRoles(roleIds);

        LocalDateTime now = LocalDateTime.now(CHINA_OFFSET);
        String trimmedKey = accountKey.trim();
        UserMapper.NewUserRow newUser = new UserMapper.NewUserRow(
                trimmedKey.getBytes(StandardCharsets.UTF_8),
                displayName.trim(),
                "ACTIVE",
                passwordEncoder.encode(rawPassword),
                1L
        );
        try {
            userMapper.insertUser(newUser);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_ACCOUNT_KEY", "账号标识已存在: " + trimmedKey);
        }

        for (AdminAuditMapper.RoleRow role : targetRoles) {
            userMapper.insertUserRole(newUser.getId(), role.id(), now);
        }

        List<String> roleCodes = targetRoles.stream().map(AdminAuditMapper.RoleRow::roleCode).toList();
        userMapper.insertLocalAuditEvent(
                actor.userId(),
                "USER_CREATE",
                "user:" + newUser.getId(),
                "SUCCESS",
                now,
                "创建账号 key=" + trimmedKey + ", roles=" + roleCodes
        );

        return new UserView(
                String.valueOf(newUser.getId()),
                trimmedKey,
                newUser.getDisplayName(),
                "ACTIVE",
                1L,
                roleCodes
        );
    }

    @Transactional
    public UserView updateUser(AuthPrincipal actor, long userId, String displayName, String stateCode) {
        return applyUserMutation(actor, userId, displayName, stateCode, LocalDateTime.now(CHINA_OFFSET));
    }

    @Transactional
    public UserView applyUserMutation(AuthPrincipal actor,
                                      long userId,
                                      String displayName,
                                      String stateCode,
                                      LocalDateTime now) {
        UserMapper.UserAccountRow existing = userMapper.findById(userId);
        if (existing == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户账号不存在");
        }
        String normalizedDisplayName = normalizeOptionalBlank(displayName);
        String normalizedState = normalizeOptionalBlank(stateCode);
        if (normalizedState != null && !("ACTIVE".equals(normalizedState) || "DISABLED".equals(normalizedState))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_USER_STATE", "账号状态仅支持 ACTIVE 或 DISABLED");
        }
        if (normalizedDisplayName == null && normalizedState == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_UPDATE", "未提供可更新的账号字段");
        }

        adminAuditMapper.updateUser(userId, normalizedDisplayName, normalizedState);
        userMapper.insertLocalAuditEvent(
                actor.userId(),
                "DISABLED".equals(normalizedState) ? "ACCOUNT_DISABLE" : "USER_UPDATE",
                "user:" + userId,
                "SUCCESS",
                now,
                "更新账号 displayName=" + normalizedDisplayName + ", stateCode=" + normalizedState
        );

        if ("DISABLED".equals(normalizedState)) {
            sessionRepository.revokeAllUserSessions(userId);
        }
        return getUser(userId);
    }

    public List<AdminAuditMapper.RoleRow> validateRoleAssignmentCandidate(long userId, List<String> roleIdStrings) {
        UserMapper.UserAccountRow existing = userMapper.findById(userId);
        if (existing == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "用户账号不存在");
        }
        return resolveAndValidateRoles(parseRoleIds(roleIdStrings));
    }

    @Transactional
    public UserView assignRoles(AuthPrincipal actor, long userId, List<String> roleIdStrings) {
        return applyRoleAssignment(actor, userId, roleIdStrings, LocalDateTime.now(CHINA_OFFSET));
    }

    @Transactional
    public UserView applyRoleAssignment(AuthPrincipal actor,
                                        long userId,
                                        List<String> roleIdStrings,
                                        LocalDateTime now) {
        List<AdminAuditMapper.RoleRow> targetRoles = validateRoleAssignmentCandidate(userId, roleIdStrings);
        adminAuditMapper.revokeActiveUserRoles(userId, now);
        for (AdminAuditMapper.RoleRow role : targetRoles) {
            userMapper.insertUserRole(userId, role.id(), now);
        }
        List<String> roleCodes = targetRoles.stream().map(AdminAuditMapper.RoleRow::roleCode).toList();
        userMapper.insertLocalAuditEvent(
                actor.userId(),
                "ROLE_ASSIGNMENT",
                "user:" + userId,
                "SUCCESS",
                now,
                "更新角色授权 roles=" + roleCodes
        );
        sessionRepository.revokeAllUserSessions(userId);
        return getUser(userId);
    }

    public List<RoleAccessView> listRoles() {
        return adminAuditMapper.findAllRoles().stream()
                .map(this::toRoleAccessView)
                .toList();
    }

    public AdminAuditMapper.RoleRow validateAccessPolicyCandidate(long roleId, List<String> permissionCodes) {
        AdminAuditMapper.RoleRow role = adminAuditMapper.findRoleById(roleId);
        if (role == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ROLE_NOT_FOUND", "角色不存在");
        }
        Set<String> uniquePermissions = new LinkedHashSet<>(permissionCodes == null ? List.of() : permissionCodes);
        RoleSeparationPolicy.validateAccessPolicyUpdate(role.roleCode(), uniquePermissions);
        return role;
    }

    @Transactional
    public RoleAccessView updateRoleAccessPolicy(AuthPrincipal actor,
                                                 long roleId,
                                                 List<String> permissionCodes,
                                                 List<DataScopeItem> dataScopes) {
        return applyAccessPolicy(actor, roleId, permissionCodes, dataScopes, LocalDateTime.now(CHINA_OFFSET));
    }

    @Transactional
    public RoleAccessView applyAccessPolicy(AuthPrincipal actor,
                                            long roleId,
                                            List<String> permissionCodes,
                                            List<DataScopeItem> dataScopes,
                                            LocalDateTime now) {
        AdminAuditMapper.RoleRow role = validateAccessPolicyCandidate(roleId, permissionCodes);
        Set<String> uniquePermissions = new LinkedHashSet<>(permissionCodes == null ? List.of() : permissionCodes);

        adminAuditMapper.deleteRolePermissions(roleId);
        for (String perm : uniquePermissions) {
            if (perm != null && !perm.isBlank()) {
                adminAuditMapper.insertRolePermission(roleId, perm.trim().getBytes(StandardCharsets.UTF_8));
            }
        }

        if (dataScopes != null) {
            adminAuditMapper.deleteRoleDataScopes(roleId);
            Set<String> seenScopes = new LinkedHashSet<>();
            for (DataScopeItem item : dataScopes) {
                if (item != null && item.scopeType() != null && !item.scopeType().isBlank()
                        && item.scopeKey() != null && !item.scopeKey().isBlank()) {
                    String composite = item.scopeType().trim() + ":" + item.scopeKey().trim();
                    if (seenScopes.add(composite)) {
                        adminAuditMapper.insertRoleDataScope(
                                roleId,
                                item.scopeType().trim(),
                                item.scopeKey().trim().getBytes(StandardCharsets.UTF_8)
                        );
                    }
                }
            }
        }

        userMapper.insertLocalAuditEvent(
                actor.userId(),
                "ACCESS_POLICY_UPDATE",
                "role:" + roleId,
                "SUCCESS",
                now,
                "更新角色权限策略 roleCode=" + role.roleCode() + ", permissions=" + uniquePermissions
        );

        List<Long> affectedUserIds = adminAuditMapper.findActiveUserIdsByRoleId(roleId);
        for (Long uid : affectedUserIds) {
            sessionRepository.revokeAllUserSessions(uid);
        }
        return toRoleAccessView(role);
    }

    private RoleAccessView toRoleAccessView(AdminAuditMapper.RoleRow role) {
        List<String> permissions = adminAuditMapper.findPermissionsByRoleId(role.id());
        List<DataScopeItem> scopes = adminAuditMapper.findDataScopesByRoleId(role.id())
                .stream()
                .map(s -> new DataScopeItem(s.scopeType(), s.scopeKey()))
                .toList();
        return new RoleAccessView(
                String.valueOf(role.id()),
                role.roleCode(),
                role.roleName(),
                permissions,
                scopes
        );
    }

    private List<AdminAuditMapper.RoleRow> resolveAndValidateRoles(List<Long> roleIds) {
        List<AdminAuditMapper.RoleRow> targetRoles = adminAuditMapper.findRolesByIds(roleIds);
        if (targetRoles.size() != roleIds.size()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "ROLE_NOT_FOUND", "包含不存在的角色标识");
        }
        List<String> roleCodes = targetRoles.stream().map(AdminAuditMapper.RoleRow::roleCode).toList();
        RoleSeparationPolicy.validateRoleAssignment(roleCodes);
        return targetRoles;
    }

    private static List<Long> parseRoleIds(List<String> roleIdStrings) {
        if (roleIdStrings == null || roleIdStrings.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_ROLE_ASSIGNMENT", "至少须指定一个有效角色");
        }
        Set<Long> parsed = new LinkedHashSet<>();
        for (String raw : roleIdStrings) {
            try {
                parsed.add(Long.parseLong(raw));
            } catch (Exception ex) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_ROLE_ID", "角色标识格式无效: " + raw);
            }
        }
        return new ArrayList<>(parsed);
    }

    private static Long parseOptionalLong(String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", field + " 格式无效");
        }
    }

    private static String normalizeOptionalBlank(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }

    public record UserView(
            String userId,
            String accountKey,
            String displayName,
            String stateCode,
            long credentialVersion,
            List<String> roleCodes
    ) {
    }

    public record RoleAccessView(
            String roleId,
            String roleCode,
            String roleName,
            List<String> permissionCodes,
            List<DataScopeItem> dataScopes
    ) {
    }
}
