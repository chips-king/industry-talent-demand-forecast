package io.github.chipsking.talentforecast.user.interfaces.web;

import io.github.chipsking.talentforecast.user.domain.DataScopeItem;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 登录认证与当前会话视图（严禁包含密码摘要）。
 */
public record SessionView(
        String userId,
        String accountKey,
        String displayName,
        List<String> roleCodes,
        List<String> permissionCodes,
        List<DataScopeItem> dataScopes,
        String accessToken,
        OffsetDateTime expiresAt
) {
}
