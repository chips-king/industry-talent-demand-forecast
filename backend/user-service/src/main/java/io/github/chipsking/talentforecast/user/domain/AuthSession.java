package io.github.chipsking.talentforecast.user.domain;

import java.time.Instant;
import java.util.List;

public record AuthSession(
        String sessionId,
        long userId,
        String accountKey,
        String displayName,
        long credentialVersion,
        List<String> roleCodes,
        List<String> permissionCodes,
        List<DataScopeItem> dataScopes,
        Instant expiresAt
) {
}
