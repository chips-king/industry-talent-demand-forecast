package io.github.chipsking.talentforecast.user.interfaces.web;

import io.github.chipsking.talentforecast.user.application.CriticalOperationService;
import io.github.chipsking.talentforecast.user.application.UserManagementService;
import io.github.chipsking.talentforecast.user.domain.AuthPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserManagementService userManagementService;
    private final CriticalOperationService criticalOperationService;

    public UserController(UserManagementService userManagementService,
                          CriticalOperationService criticalOperationService) {
        this.userManagementService = userManagementService;
        this.criticalOperationService = criticalOperationService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('user:read')")
    public ResponseEntity<PageView<UserManagementService.UserView>> listUsers(
            @RequestParam(required = false) String cursor,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) String stateCode) {
        return ResponseEntity.ok(userManagementService.listUsers(cursor, limit, stateCode));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('user:create')")
    public ResponseEntity<UserManagementService.UserView> createUser(
            @AuthenticationPrincipal AuthPrincipal actor,
            @Valid @RequestBody CreateUserRequest request) {
        UserManagementService.UserView created = userManagementService.createUser(
                actor,
                request.accountKey(),
                request.displayName(),
                request.password(),
                request.roleIds()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/{userId}")
    @PreAuthorize("hasAuthority('user:read')")
    public ResponseEntity<UserManagementService.UserView> getUser(@PathVariable long userId) {
        return ResponseEntity.ok(userManagementService.getUser(userId));
    }

    @PutMapping("/{userId}")
    @PreAuthorize("hasAuthority('user:disable')")
    public ResponseEntity<?> updateUser(
            @AuthenticationPrincipal AuthPrincipal actor,
            @PathVariable long userId,
            @RequestBody UpdateUserRequest request) {
        if ("DISABLED".equalsIgnoreCase(request.stateCode() == null ? null : request.stateCode().trim())
                && criticalOperationService.requiresDualReview("ACCOUNT_DISABLE")) {
            return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .body(criticalOperationService.initiateAccountDisable(actor, userId, request.displayName()));
        }
        return ResponseEntity.ok(userManagementService.updateUser(actor, userId, request.displayName(), request.stateCode()));
    }

    @PutMapping("/{userId}/roles")
    @PreAuthorize("hasAuthority('role:assign')")
    public ResponseEntity<?> assignRoles(
            @AuthenticationPrincipal AuthPrincipal actor,
            @PathVariable long userId,
            @Valid @RequestBody RoleAssignmentRequest request) {
        if (criticalOperationService.requiresDualReview("ROLE_ASSIGNMENT")) {
            return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .body(criticalOperationService.initiateRoleAssignment(actor, userId, request.roleIds()));
        }
        return ResponseEntity.ok(userManagementService.assignRoles(actor, userId, request.roleIds()));
    }

    public record CreateUserRequest(
            @NotBlank(message = "账号标识不能为空") String accountKey,
            @NotBlank(message = "显示名称不能为空") String displayName,
            @NotBlank(message = "初始密码不能为空") @Size(min = 6, max = 128, message = "密码长度须为 6～128 位") String password,
            @NotEmpty(message = "至少须指定一个角色") List<String> roleIds
    ) {
    }

    public record UpdateUserRequest(
            String displayName,
            String stateCode
    ) {
    }

    public record RoleAssignmentRequest(
            @NotEmpty(message = "至少须指定一个角色") List<String> roleIds
    ) {
    }
}
