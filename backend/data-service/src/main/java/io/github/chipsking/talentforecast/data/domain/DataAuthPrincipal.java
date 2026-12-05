package io.github.chipsking.talentforecast.data.domain;

import java.util.List;

public record DataAuthPrincipal(
        long userId,
        String sessionId,
        String accountKey,
        String displayName,
        long credentialVersion,
        List<String> roleCodes,
        List<String> permissionCodes
) {
}
