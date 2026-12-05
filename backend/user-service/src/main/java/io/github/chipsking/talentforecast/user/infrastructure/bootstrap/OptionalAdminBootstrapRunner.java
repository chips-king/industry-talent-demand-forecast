package io.github.chipsking.talentforecast.user.infrastructure.bootstrap;

import io.github.chipsking.talentforecast.user.infrastructure.persistence.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * 仅在部署环境变量显式传入初始管理员口令时执行一次性引导创建，避免源码或 SQL 硬编码口令。
 */
@Component
public class OptionalAdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(OptionalAdminBootstrapRunner.class);

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final String adminAccountKey;
    private final String adminPassword;
    private final String adminDisplayName;

    public OptionalAdminBootstrapRunner(
            UserMapper userMapper,
            PasswordEncoder passwordEncoder,
            @Value("${app.bootstrap.admin-account-key:}") String adminAccountKey,
            @Value("${app.bootstrap.admin-password:}") String adminPassword,
            @Value("${app.bootstrap.admin-display-name:系统管理员}") String adminDisplayName) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.adminAccountKey = adminAccountKey;
        this.adminPassword = adminPassword;
        this.adminDisplayName = adminDisplayName;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (adminAccountKey == null || adminAccountKey.isBlank() || adminPassword == null || adminPassword.isBlank()) {
            return;
        }
        byte[] keyBytes = adminAccountKey.trim().getBytes(StandardCharsets.UTF_8);
        if (userMapper.findByAccountKeyBytes(keyBytes) != null) {
            return;
        }
        Long adminRoleId = userMapper.findRoleIdByCodeBytes("SYSTEM_ADMIN".getBytes(StandardCharsets.UTF_8));
        if (adminRoleId == null) {
            return;
        }
        UserMapper.NewUserRow row = new UserMapper.NewUserRow(
                keyBytes,
                adminDisplayName,
                "ACTIVE",
                passwordEncoder.encode(adminPassword),
                1L
        );
        userMapper.insertUser(row);
        userMapper.insertUserRole(row.getId(), adminRoleId, LocalDateTime.now(ZoneOffset.ofHours(8)));
        log.info("Bootstrapped initial SYSTEM_ADMIN account key={}", adminAccountKey.trim());
    }
}
