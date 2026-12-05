package io.github.chipsking.talentforecast.user.application;

import io.github.chipsking.talentforecast.user.domain.ApiException;
import io.github.chipsking.talentforecast.user.domain.AuthPrincipal;
import io.github.chipsking.talentforecast.user.infrastructure.persistence.AdminAuditMapper;
import io.github.chipsking.talentforecast.user.infrastructure.persistence.UserMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Service
public class SystemConfigService {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);

    private final AdminAuditMapper adminAuditMapper;
    private final UserMapper userMapper;

    public SystemConfigService(AdminAuditMapper adminAuditMapper, UserMapper userMapper) {
        this.adminAuditMapper = adminAuditMapper;
        this.userMapper = userMapper;
    }

    public List<SystemConfigView> listAll() {
        return adminAuditMapper.findAllSystemConfigs().stream()
                .map(SystemConfigService::toView)
                .toList();
    }

    public SystemConfigView getByKey(String configKey) {
        AdminAuditMapper.SystemConfigRow row = adminAuditMapper.findSystemConfigByKey(configKey.getBytes(StandardCharsets.UTF_8));
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CONFIG_NOT_FOUND", "系统参数不存在: " + configKey);
        }
        return toView(row);
    }

    @Transactional
    public SystemConfigView update(AuthPrincipal actor, String configKey, String configValue, String description) {
        byte[] keyBytes = configKey.getBytes(StandardCharsets.UTF_8);
        AdminAuditMapper.SystemConfigRow existing = adminAuditMapper.findSystemConfigByKey(keyBytes);
        if (existing == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CONFIG_NOT_FOUND", "系统参数不存在: " + configKey);
        }
        LocalDateTime now = LocalDateTime.now(CHINA_OFFSET);
        String trimmedDesc = (description != null && !description.isBlank()) ? description.trim() : null;
        adminAuditMapper.updateSystemConfig(keyBytes, configValue, trimmedDesc, actor.userId(), now);

        userMapper.insertLocalAuditEvent(
                actor.userId(),
                "SYSTEM_CONFIG_UPDATE",
                "system_config:" + configKey,
                "SUCCESS",
                now,
                "old=" + existing.configValue() + " -> new=" + configValue
        );
        return getByKey(configKey);
    }

    private static SystemConfigView toView(AdminAuditMapper.SystemConfigRow row) {
        return new SystemConfigView(
                row.configKey(),
                row.configValue(),
                row.description(),
                row.updatedBy() == null ? null : String.valueOf(row.updatedBy()),
                OffsetDateTime.of(row.updatedAt(), CHINA_OFFSET)
        );
    }

    public record SystemConfigView(
            String configKey,
            String configValue,
            String description,
            String updatedBy,
            OffsetDateTime updatedAt
    ) {
    }
}
