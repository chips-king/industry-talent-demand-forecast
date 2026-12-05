package io.github.chipsking.talentforecast.ai.domain;

import java.util.List;

public record AiAuthPrincipal(
        long userId,
        String sessionId,
        String accountKey,
        String displayName,
        long credentialVersion,
        List<String> roleCodes,
        List<String> permissionCodes
) {
}
