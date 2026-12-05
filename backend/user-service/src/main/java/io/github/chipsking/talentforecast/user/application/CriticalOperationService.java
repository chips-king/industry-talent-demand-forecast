package io.github.chipsking.talentforecast.user.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.chipsking.talentforecast.user.domain.ApiException;
import io.github.chipsking.talentforecast.user.domain.AuthPrincipal;
import io.github.chipsking.talentforecast.user.domain.DataScopeItem;
import io.github.chipsking.talentforecast.user.infrastructure.persistence.AdminAuditMapper;
import io.github.chipsking.talentforecast.user.infrastructure.persistence.CriticalOperationMapper;
import io.github.chipsking.talentforecast.user.infrastructure.persistence.UserMapper;
import io.github.chipsking.talentforecast.user.interfaces.web.PageView;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

// Implements: REQ-11, AC-11
@Service
public class CriticalOperationService {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);
    private static final Set<String> DEFAULT_CRITICAL_OPERATIONS = Set.of(
            "ACCOUNT_DISABLE", "ROLE_ASSIGNMENT", "ACCESS_POLICY_UPDATE");

    private final CriticalOperationMapper operationMapper;
    private final AdminAuditMapper adminAuditMapper;
    private final UserMapper userMapper;
    private final UserManagementService userManagementService;
    private final ObjectMapper objectMapper;

    public CriticalOperationService(CriticalOperationMapper operationMapper,
                                    AdminAuditMapper adminAuditMapper,
                                    UserMapper userMapper,
                                    UserManagementService userManagementService,
                                    ObjectMapper objectMapper) {
        this.operationMapper = operationMapper;
        this.adminAuditMapper = adminAuditMapper;
        this.userMapper = userMapper;
        this.userManagementService = userManagementService;
        this.objectMapper = objectMapper;
    }

    public PageView<CriticalOperationView> listOperations(String stateCode, String cursorStr, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), 100);
        Long cursor = parseOptionalLong(cursorStr, "cursor");
        String normState = (stateCode == null || stateCode.isBlank()) ? null : stateCode.trim().toUpperCase(Locale.ROOT);
        int req = getRequiredReviewers();
        List<CriticalOperationMapper.CriticalOperationRow> rows = operationMapper.queryOperations(
                normState, cursor, safeLimit + 1);
        boolean hasMore = rows.size() > safeLimit;
        List<CriticalOperationMapper.CriticalOperationRow> pageRows = hasMore ? rows.subList(0, safeLimit) : rows;
        String nextCursor = hasMore ? String.valueOf(pageRows.get(pageRows.size() - 1).id()) : null;
        long total = operationMapper.countOperations(normState);
        List<CriticalOperationView> views = pageRows.stream().map(r -> toView(r, req)).toList();
        return new PageView<>(views, nextCursor, total);
    }

    public CriticalOperationView getOperation(long operationId) {
        CriticalOperationMapper.CriticalOperationRow row = operationMapper.findById(operationId);
        if (row == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CRITICAL_OPERATION_NOT_FOUND", "关键操作不存在: " + operationId);
        }
        return toView(row, getRequiredReviewers());
    }

    @Transactional
    public CriticalOperationView initiateGenericOperation(AuthPrincipal actor,
                                                          String operationCode,
                                                          String targetType,
                                                          String targetId,
                                                          Map<String, Object> payload) {
        if (operationCode == null || operationCode.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_OPERATION_CODE", "关键操作编码不能为空");
        }
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("targetType", targetType == null || targetType.isBlank() ? "CUSTOM" : targetType.trim());
        envelope.put("targetId", targetId == null ? "" : targetId.trim());
        if (payload != null) {
            envelope.putAll(payload);
        }
        return insertPendingOperation(actor.userId(), operationCode.trim().toUpperCase(Locale.ROOT), envelope);
    }

    @Transactional
    public CriticalOperationView initiateAccountDisable(AuthPrincipal actor, long userId, String displayName) {
        userManagementService.getUser(userId);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("targetType", "USER");
        envelope.put("targetId", String.valueOf(userId));
        envelope.put("stateCode", "DISABLED");
        if (displayName != null && !displayName.isBlank()) {
            envelope.put("displayName", displayName.trim());
        }
        return insertPendingOperation(actor.userId(), "ACCOUNT_DISABLE", envelope);
    }

    @Transactional
    public CriticalOperationView initiateRoleAssignment(AuthPrincipal actor, long userId, List<String> roleIdStrings) {
        userManagementService.validateRoleAssignmentCandidate(userId, roleIdStrings);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("targetType", "USER");
        envelope.put("targetId", String.valueOf(userId));
        envelope.put("roleIds", roleIdStrings);
        return insertPendingOperation(actor.userId(), "ROLE_ASSIGNMENT", envelope);
    }

    @Transactional
    public CriticalOperationView initiateAccessPolicyUpdate(AuthPrincipal actor,
                                                            long roleId,
                                                            List<String> permissionCodes,
                                                            List<DataScopeItem> dataScopes) {
        userManagementService.validateAccessPolicyCandidate(roleId, permissionCodes);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("targetType", "ROLE");
        envelope.put("targetId", String.valueOf(roleId));
        envelope.put("permissionCodes", permissionCodes == null ? List.of() : permissionCodes);
        if (dataScopes != null) {
            envelope.put("dataScopes", dataScopes);
        }
        return insertPendingOperation(actor.userId(), "ACCESS_POLICY_UPDATE", envelope);
    }

    @Transactional
    public CriticalOperationView submitReview(AuthPrincipal actor,
                                              long operationId,
                                              String decisionRaw,
                                              String reason) {
        CriticalOperationMapper.CriticalOperationRow op = operationMapper.findByIdForUpdate(operationId);
        if (op == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CRITICAL_OPERATION_NOT_FOUND", "关键操作不存在: " + operationId);
        }
        if (!"PENDING".equalsIgnoreCase(op.stateCode())) {
            throw new ApiException(HttpStatus.CONFLICT, "OPERATION_ALREADY_RESOLVED",
                    "该关键操作已结束复核（当前状态：" + op.stateCode() + "）");
        }
        if (actor.userId() == op.initiatorId()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "SELF_REVIEW_FORBIDDEN",
                    "禁止自审：发起人与独立复核人不能为同一账号");
        }

        String decision = normalizeDecision(decisionRaw);
        LocalDateTime now = LocalDateTime.now(CHINA_OFFSET);
        try {
            operationMapper.insertReview(operationId, actor.userId(), decision, reason, now);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "DUPLICATE_REVIEW", "同一复核人不可重复提交复核意见", ex);
        }

        if ("REJECTED".equals(decision)) {
            operationMapper.updateState(operationId, "REJECTED");
            userMapper.insertLocalAuditEvent(
                    actor.userId(),
                    "CRITICAL_OPERATION_REJECTED",
                    "critical_operation:" + operationId,
                    "REJECTED",
                    now,
                    "operationCode=" + op.operationCode() + ", reason=" + (reason == null ? "" : reason)
            );
            return getOperation(operationId);
        }

        int required = getRequiredReviewers();
        int approvedCount = operationMapper.countApprovedReviews(operationId);
        if (approvedCount >= required) {
            executeApprovedOperation(actor, op, now);
            operationMapper.updateState(operationId, "EXECUTED");
            userMapper.insertLocalAuditEvent(
                    actor.userId(),
                    "CRITICAL_OPERATION_EXECUTED",
                    "critical_operation:" + operationId,
                    "SUCCESS",
                    now,
                    "operationCode=" + op.operationCode() + ", requiredReviewers=" + required + ", approved=" + approvedCount
            );
        } else {
            userMapper.insertLocalAuditEvent(
                    actor.userId(),
                    "CRITICAL_OPERATION_REVIEWED",
                    "critical_operation:" + operationId,
                    "PENDING",
                    now,
                    "operationCode=" + op.operationCode() + ", approved=" + approvedCount + "/" + required
            );
        }
        return getOperation(operationId);
    }

    private void executeApprovedOperation(AuthPrincipal reviewer,
                                          CriticalOperationMapper.CriticalOperationRow op,
                                          LocalDateTime now) {
        JsonNode payload = readPayloadJson(op.targetRef());
        switch (op.operationCode()) {
            case "ACCOUNT_DISABLE" -> {
                long targetUserId = Long.parseLong(payload.path("targetId").asText());
                String displayName = payload.hasNonNull("displayName") ? payload.get("displayName").asText() : null;
                userManagementService.applyUserMutation(reviewer, targetUserId, displayName, "DISABLED", now);
            }
            case "ROLE_ASSIGNMENT" -> {
                long targetUserId = Long.parseLong(payload.path("targetId").asText());
                List<String> roleIds = objectMapper.convertValue(payload.path("roleIds"), new TypeReference<>() {});
                userManagementService.applyRoleAssignment(reviewer, targetUserId, roleIds, now);
            }
            case "ACCESS_POLICY_UPDATE" -> {
                long targetRoleId = Long.parseLong(payload.path("targetId").asText());
                List<String> perms = objectMapper.convertValue(payload.path("permissionCodes"), new TypeReference<>() {});
                List<DataScopeItem> scopes = payload.hasNonNull("dataScopes")
                        ? objectMapper.convertValue(payload.get("dataScopes"), new TypeReference<>() {})
                        : null;
                userManagementService.applyAccessPolicy(reviewer, targetRoleId, perms, scopes, now);
            }
            default -> {
                // Custom/other audited critical operations complete via state transition & audit
            }
        }
    }

    private CriticalOperationView insertPendingOperation(long initiatorId, String operationCode, Map<String, Object> envelope) {
        LocalDateTime now = LocalDateTime.now(CHINA_OFFSET);
        String targetRefJson = serializeJson(envelope);
        CriticalOperationMapper.NewCriticalOperationRow row = new CriticalOperationMapper.NewCriticalOperationRow(
                initiatorId, operationCode, targetRefJson, now, "PENDING"
        );
        operationMapper.insertOperation(row);
        userMapper.insertLocalAuditEvent(
                initiatorId,
                "CRITICAL_OPERATION_INITIATED",
                "critical_operation:" + row.getId(),
                "PENDING",
                now,
                "operationCode=" + operationCode + ", target=" + targetRefJson
        );
        return getOperation(row.getId());
    }

    public boolean requiresDualReview(String operationCode) {
        if (operationCode == null || operationCode.isBlank()) {
            return false;
        }
        String normalized = operationCode.trim().toUpperCase(Locale.ROOT);
        AdminAuditMapper.SystemConfigRow cfg = adminAuditMapper.findSystemConfigByKey(
                "security.dual_review.critical_operations".getBytes(StandardCharsets.UTF_8));
        if (cfg == null || cfg.configValue() == null || cfg.configValue().isBlank()) {
            return DEFAULT_CRITICAL_OPERATIONS.contains(normalized);
        }
        try {
            JsonNode arrayNode = objectMapper.readTree(cfg.configValue());
            if (!arrayNode.isArray()) {
                throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INVALID_SYSTEM_CONFIG",
                        "系统参数 security.dual_review.critical_operations 必须为 JSON 数组");
            }
            Set<String> configured = new LinkedHashSet<>();
            for (JsonNode item : arrayNode) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    configured.add(item.asText().trim().toUpperCase(Locale.ROOT));
                }
            }
            return configured.contains(normalized);
        } catch (ApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INVALID_SYSTEM_CONFIG",
                    "系统参数 security.dual_review.critical_operations 解析失败", ex);
        }
    }

    private int getRequiredReviewers() {
        AdminAuditMapper.SystemConfigRow cfg = adminAuditMapper.findSystemConfigByKey(
                "security.dual_review.required_reviewers".getBytes(StandardCharsets.UTF_8));
        if (cfg != null && cfg.configValue() != null) {
            try {
                int parsed = Integer.parseInt(cfg.configValue().trim());
                if (parsed < 1) {
                    throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INVALID_SYSTEM_CONFIG",
                            "系统参数 security.dual_review.required_reviewers 必须为正整数");
                }
                return parsed;
            } catch (NumberFormatException ex) {
                throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INVALID_SYSTEM_CONFIG",
                        "系统参数 security.dual_review.required_reviewers 格式无效: " + cfg.configValue(), ex);
            }
        }
        return 1;
    }

    private CriticalOperationView toView(CriticalOperationMapper.CriticalOperationRow row, int requiredReviewers) {
        JsonNode payload = readPayloadJson(row.targetRef());
        String targetType = payload.path("targetType").asText("TARGET");
        String targetId = payload.path("targetId").asText(row.targetRef());
        List<CriticalReviewItem> reviews = operationMapper.findReviewsByOperationId(row.id()).stream()
                .map(r -> new CriticalReviewItem(
                        String.valueOf(r.reviewerId()),
                        r.decisionCode(),
                        r.reason(),
                        OffsetDateTime.of(r.reviewedAt(), CHINA_OFFSET)
                ))
                .toList();
        int approved = (int) reviews.stream().filter(r -> "APPROVED".equals(r.decisionCode())).count();
        boolean resolved = "EXECUTED".equalsIgnoreCase(row.stateCode()) || "REJECTED".equalsIgnoreCase(row.stateCode());
        OffsetDateTime resolvedAt = resolved && !reviews.isEmpty() ? reviews.get(reviews.size() - 1).reviewedAt() : null;
        return new CriticalOperationView(
                String.valueOf(row.id()),
                row.operationCode(),
                targetType,
                targetId,
                row.stateCode(),
                requiredReviewers,
                approved,
                String.valueOf(row.initiatorId()),
                OffsetDateTime.of(row.requestedAt(), CHINA_OFFSET),
                resolvedAt,
                reviews
        );
    }

    private static String normalizeDecision(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REVIEW_DECISION", "复核决定不能为空");
        }
        String up = raw.trim().toUpperCase(Locale.ROOT);
        if ("APPROVE".equals(up) || "APPROVED".equals(up)) return "APPROVED";
        if ("REJECT".equals(up) || "REJECTED".equals(up)) return "REJECTED";
        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REVIEW_DECISION", "decision 必须为 APPROVED 或 REJECTED");
    }

    private JsonNode readPayloadJson(String raw) {
        try {
            return objectMapper.readTree(raw);
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private String serializeJson(Object o) {
        try {
            return objectMapper.writeValueAsString(o);
        } catch (Exception ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "SERIALIZATION_ERROR", "JSON 序列化失败", ex);
        }
    }

    private static Long parseOptionalLong(String value, String field) {
        if (value == null || value.isBlank()) return null;
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARAMETER", field + " 格式无效");
        }
    }

    public record CriticalReviewItem(
            String reviewerId,
            String decisionCode,
            String reason,
            OffsetDateTime reviewedAt
    ) {}

    public record CriticalOperationView(
            String operationId,
            String operationType,
            String targetType,
            String targetId,
            String stateCode,
            int requiredReviewers,
            int approvedReviewers,
            String initiatorId,
            OffsetDateTime createdAt,
            OffsetDateTime resolvedAt,
            List<CriticalReviewItem> reviews
    ) {}
}
