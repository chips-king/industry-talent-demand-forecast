package io.github.chipsking.talentforecast.user.interfaces.web;

import io.github.chipsking.talentforecast.user.application.SystemConfigService;
import io.github.chipsking.talentforecast.user.domain.AuthPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/system-configs")
public class SystemConfigController {

    private final SystemConfigService systemConfigService;

    public SystemConfigController(SystemConfigService systemConfigService) {
        this.systemConfigService = systemConfigService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('system_config:read')")
    public ResponseEntity<List<SystemConfigService.SystemConfigView>> listAll() {
        return ResponseEntity.ok(systemConfigService.listAll());
    }

    @GetMapping("/{configKey}")
    @PreAuthorize("hasAuthority('system_config:read')")
    public ResponseEntity<SystemConfigService.SystemConfigView> getByKey(@PathVariable String configKey) {
        return ResponseEntity.ok(systemConfigService.getByKey(configKey));
    }

    @PutMapping("/{configKey}")
    @PreAuthorize("hasAuthority('system_config:write')")
    public ResponseEntity<SystemConfigService.SystemConfigView> update(
            @AuthenticationPrincipal AuthPrincipal actor,
            @PathVariable String configKey,
            @Valid @RequestBody SystemConfigRequest request) {
        return ResponseEntity.ok(systemConfigService.update(actor, configKey, request.configValue(), request.description()));
    }

    public record SystemConfigRequest(
            @NotBlank(message = "参数取值不能为空") String configValue,
            String description
    ) {
    }
}
