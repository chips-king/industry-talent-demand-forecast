package io.github.chipsking.talentforecast.user.interfaces.web;

import io.github.chipsking.talentforecast.user.application.AuditService;
import io.github.chipsking.talentforecast.user.application.SystemConfigService;
import io.github.chipsking.talentforecast.user.application.UserManagementService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部服务调用接口（受 InternalTokenFilter 强制保护）。
 */
@RestController
@RequestMapping("/internal/v1")
public class InternalUserController {

    private final AuditService auditService;
    private final SystemConfigService systemConfigService;
    private final UserManagementService userManagementService;

    public InternalUserController(AuditService auditService,
                                  SystemConfigService systemConfigService,
                                  UserManagementService userManagementService) {
        this.auditService = auditService;
        this.systemConfigService = systemConfigService;
        this.userManagementService = userManagementService;
    }

    @PostMapping("/audit-events")
    public ResponseEntity<Void> ingestAuditEvent(@RequestBody AuditService.CrossServiceAuditCommand cmd) {
        auditService.ingestCrossServiceEvent(cmd);
        return ResponseEntity.accepted().build();
    }

    @GetMapping("/system-configs/{configKey}")
    public ResponseEntity<SystemConfigService.SystemConfigView> getSystemConfig(@PathVariable String configKey) {
        return ResponseEntity.ok(systemConfigService.getByKey(configKey));
    }

    @GetMapping("/users/{userId}")
    public ResponseEntity<UserManagementService.UserView> getUser(@PathVariable long userId) {
        return ResponseEntity.ok(userManagementService.getUser(userId));
    }
}
