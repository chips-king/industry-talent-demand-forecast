package io.github.chipsking.talentforecast.curriculum.domain;

import java.util.List;

public record CurriculumAuthPrincipal(
        long userId,
        String sessionId,
        String accountKey,
        String displayName,
        long credentialVersion,
        List<String> roleCodes,
        List<String> permissionCodes
) {
}
