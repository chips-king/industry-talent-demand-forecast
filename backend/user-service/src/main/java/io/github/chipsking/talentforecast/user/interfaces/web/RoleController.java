package io.github.chipsking.talentforecast.user.interfaces.web;

import io.github.chipsking.talentforecast.user.application.CriticalOperationService;
import io.github.chipsking.talentforecast.user.application.UserManagementService;
import io.github.chipsking.talentforecast.user.domain.AuthPrincipal;
import io.github.chipsking.talentforecast.user.domain.DataScopeItem;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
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
@RequestMapping("/api/v1/roles")
public class RoleController {

    private final UserManagementService userManagementService;
    private final CriticalOperationService criticalOperationService;

    public RoleController(UserManagementService userManagementService,
                          CriticalOperationService criticalOperationService) {
        this.userManagementService = userManagementService;
        this.criticalOperationService = criticalOperationService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('role:read')")
    public ResponseEntity<List<UserManagementService.RoleAccessView>> listRoles() {
        return ResponseEntity.ok(userManagementService.listRoles());
    }

    @PutMapping("/{roleId}/access-policy")
    @PreAuthorize("hasAuthority('access_policy:write')")
    public ResponseEntity<?> updateAccessPolicy(
            @AuthenticationPrincipal AuthPrincipal actor,
            @PathVariable long roleId,
            @Valid @RequestBody RoleAccessRequest request) {
        if (criticalOperationService.requiresDualReview("ACCESS_POLICY_UPDATE")) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(
                    criticalOperationService.initiateAccessPolicyUpdate(
                            actor, roleId, request.permissionCodes(), request.dataScopes())
            );
        }
        return ResponseEntity.ok(userManagementService.updateRoleAccessPolicy(
                actor, roleId, request.permissionCodes(), request.dataScopes()));
    }

    public record RoleAccessRequest(
            @NotNull(message = "权限集合不能为 null") List<String> permissionCodes,
            List<DataScopeItem> dataScopes
    ) {
    }
}
