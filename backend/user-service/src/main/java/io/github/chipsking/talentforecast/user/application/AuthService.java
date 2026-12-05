package io.github.chipsking.talentforecast.user.application;

import io.github.chipsking.talentforecast.user.domain.ApiException;
import io.github.chipsking.talentforecast.user.domain.AuthPrincipal;
import io.github.chipsking.talentforecast.user.domain.AuthSession;
import io.github.chipsking.talentforecast.user.domain.DataScopeItem;
import io.github.chipsking.talentforecast.user.domain.JwtTokenCodec;
import io.github.chipsking.talentforecast.user.infrastructure.persistence.UserMapper;
import io.github.chipsking.talentforecast.user.infrastructure.redis.RedisSessionRepository;
import io.github.chipsking.talentforecast.user.interfaces.web.SessionView;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

// Implements: REQ-11, AC-11, D-04
@Service
public class AuthService {

    private static final ZoneOffset CHINA_OFFSET = ZoneOffset.ofHours(8);

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenCodec jwtTokenCodec;
    private final RedisSessionRepository sessionRepository;

    public AuthService(UserMapper userMapper,
                       PasswordEncoder passwordEncoder,
                       JwtTokenCodec jwtTokenCodec,
                       RedisSessionRepository sessionRepository) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenCodec = jwtTokenCodec;
        this.sessionRepository = sessionRepository;
    }

    public SessionView login(String accountKey, String rawPassword) {
        String normalizedKey = accountKey.trim();
        UserMapper.UserAccountRow user = userMapper.findByAccountKeyBytes(normalizedKey.getBytes(StandardCharsets.UTF_8));
        LocalDateTime now = LocalDateTime.now(CHINA_OFFSET);

        if (user == null) {
            userMapper.insertLocalAuditEvent(
                    null, "LOGIN", "account:" + normalizedKey, "FAILURE", now, "账号不存在");
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "账号或密码不正确");
        }
        if (!"ACTIVE".equals(user.stateCode())) {
            userMapper.insertLocalAuditEvent(
                    user.id(), "LOGIN", "account:" + normalizedKey, "FAILURE", now, "账号已停用");
            throw new ApiException(HttpStatus.UNAUTHORIZED, "ACCOUNT_DISABLED", "账号已被停用");
        }
        if (!passwordEncoder.matches(rawPassword, user.passwordHash())) {
            userMapper.insertLocalAuditEvent(
                    user.id(), "LOGIN", "account:" + normalizedKey, "FAILURE", now, "密码校验失败");
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "账号或密码不正确");
        }

        List<String> roles = userMapper.findActiveRoleCodesByUserId(user.id());
        List<String> permissions = userMapper.findActivePermissionsByUserId(user.id());
        List<DataScopeItem> scopes = userMapper.findActiveDataScopesByUserId(user.id())
                .stream()
                .map(s -> new DataScopeItem(s.scopeType(), s.scopeKey()))
                .toList();

        String sid = UUID.randomUUID().toString();
        JwtTokenCodec.IssuedToken issued = jwtTokenCodec.issue(user.id(), sid, user.credentialVersion());

        AuthSession session = new AuthSession(
                sid,
                user.id(),
                user.accountKey(),
                user.displayName(),
                user.credentialVersion(),
                roles,
                permissions,
                scopes,
                issued.expiresAt()
        );
        sessionRepository.save(session, jwtTokenCodec.getTtlSeconds());
        userMapper.insertLocalAuditEvent(
                user.id(), "LOGIN", "user:" + user.id(), "SUCCESS", now, "登录成功 sid=" + sid);

        return new SessionView(
                String.valueOf(user.id()),
                user.accountKey(),
                user.displayName(),
                roles,
                permissions,
                scopes,
                issued.token(),
                OffsetDateTime.ofInstant(issued.expiresAt(), CHINA_OFFSET)
        );
    }

    public SessionView currentSession(AuthPrincipal principal, String rawBearerToken) {
        AuthSession session = sessionRepository.findBySessionId(principal.sessionId());
        if (session == null) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "SESSION_REVOKED", "会话已失效，请重新登录");
        }
        Instant exp = session.expiresAt() != null ? session.expiresAt() : Instant.now().plusSeconds(jwtTokenCodec.getTtlSeconds());
        return new SessionView(
                String.valueOf(session.userId()),
                session.accountKey(),
                session.displayName(),
                session.roleCodes(),
                session.permissionCodes(),
                session.dataScopes(),
                rawBearerToken == null ? "" : rawBearerToken,
                OffsetDateTime.ofInstant(exp, CHINA_OFFSET)
        );
    }

    public void logout(AuthPrincipal principal) {
        sessionRepository.deleteSession(principal.sessionId(), principal.userId());
        userMapper.insertLocalAuditEvent(
                principal.userId(),
                "LOGOUT",
                "user:" + principal.userId(),
                "SUCCESS",
                LocalDateTime.now(CHINA_OFFSET),
                "主动登出 sid=" + principal.sessionId()
        );
    }

    @Transactional
    public void changePassword(AuthPrincipal principal, String oldPassword, String newPassword) {
        UserMapper.UserAccountRow user = userMapper.findById(principal.userId());
        if (user == null || !"ACTIVE".equals(user.stateCode())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "当前账号不可用");
        }
        if (!passwordEncoder.matches(oldPassword, user.passwordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "原密码不正确");
        }
        String newHash = passwordEncoder.encode(newPassword);
        userMapper.updatePasswordAndIncrementVersion(user.id(), newHash);
        userMapper.insertLocalAuditEvent(
                user.id(),
                "PASSWORD_CHANGE",
                "user:" + user.id(),
                "SUCCESS",
                LocalDateTime.now(CHINA_OFFSET),
                "修改密码并吊销历史会话"
        );
        sessionRepository.revokeAllUserSessions(user.id());
    }
}
