package io.github.chipsking.talentforecast.user.domain;

import java.util.List;

public record AuthPrincipal(
        long userId,
        String sessionId,
        String accountKey,
        String displayName,
        long credentialVersion,
        List<String> roleCodes,
        List<String> permissionCodes,
        List<DataScopeItem> dataScopes
) {
    public boolean hasPermission(String permission) {
        return permissionCodes != null && permissionCodes.contains(permission);
    }

    public boolean hasRole(String role) {
        return roleCodes != null && roleCodes.contains(role);
    }
}
