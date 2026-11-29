package com.ibrhalil.forgesys.config;

import com.ibrhalil.forgesys.entity.PlatformUser;
import com.ibrhalil.forgesys.entity.PlatformUserType;
import com.ibrhalil.forgesys.persistence.repository.PlatformUserRepository;
import com.ibrhalil.forgesys.security.refresh.RefreshTokenStore;
import com.ibrhalil.forgesys.service.PlatformAuditService;
import com.ibrhalil.forgesys.service.PlatformAuthService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.Order;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * Creates the initial platform superadmin at startup (K-50 — K-24 pattern). Idempotent
 * by email; failures are logged and swallowed so bootstrap never aborts startup.
 * With {@code reset-password=true} (one-shot container, K-62 amend 5) it instead sets the
 * configured password on the existing admin and exits the JVM before any other runner.
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
@EnableConfigurationProperties(PlatformAdminBootstrapProperties.class)
@Order(1)
public class PlatformAdminBootstrapRunner implements ApplicationRunner {

    static final int MIN_RESET_PASSWORD_LENGTH = 12;

    private final PlatformAdminBootstrapProperties properties;
    private final PlatformUserRepository platformUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final PlatformAuditService platformAuditService;
    private final RefreshTokenStore refreshTokenStore;
    private final ApplicationContext context;

    @Override
    public void run(ApplicationArguments args) {
        if (properties.resetPassword()) {
            exit(resetPassword() ? 0 : 1);
            return;
        }
        if (!properties.enabled()) {
            log.info("Platform admin bootstrap disabled, skipping");
            return;
        }
        if (!isConfigured()) {
            log.warn("Platform admin bootstrap enabled but required properties are missing, skipping");
            return;
        }
        if (platformUserRepository.existsByEmail(properties.email())) {
            log.info("Platform admin already exists (email={}), skipping bootstrap", properties.email());
            return;
        }
        try {
            PlatformUser admin = new PlatformUser();
            admin.setEmail(properties.email());
            admin.setDisplayName(properties.displayName() != null && !properties.displayName().isBlank()
                    ? properties.displayName() : properties.email());
            admin.setUserType(PlatformUserType.HUMAN);
            admin.setPasswordHash(passwordEncoder.encode(properties.password()));
            admin.setEnabled(true);
            platformUserRepository.save(admin);
            platformAuditService.record(admin.getId(), PlatformAuditService.ACTOR_SYSTEM,
                    "platform_admin_bootstrapped", "platform_user", admin.getId(), null);
            log.info("Platform admin bootstrapped (email={})", properties.email());
        } catch (Exception e) {
            log.error("Failed to bootstrap platform admin (email={})", properties.email(), e);
        }
    }

    /**
     * Recovery path: new password hash, account re-enabled + unlocked, every session ended
     * (access via {@code tokenInvalidBefore}, refresh tokens in the store). Never logs the password.
     */
    private boolean resetPassword() {
        if (!isConfigured()) {
            log.error("Platform admin password reset needs forgesys.bootstrap.platform-admin email and password");
            return false;
        }
        if (properties.password().length() < MIN_RESET_PASSWORD_LENGTH) {
            log.error("Platform admin password reset refused: password must be at least {} characters",
                    MIN_RESET_PASSWORD_LENGTH);
            return false;
        }
        try {
            PlatformUser admin = platformUserRepository.findByEmail(properties.email()).orElse(null);
            if (admin == null) {
                log.error("Platform admin password reset: no platform user with email={} (a normal start creates it)",
                        properties.email());
                return false;
            }
            if (admin.getUserType() != PlatformUserType.HUMAN) {
                log.error("Platform admin password reset refused: email={} is not a HUMAN account", properties.email());
                return false;
            }
            admin.setPasswordHash(passwordEncoder.encode(properties.password()));
            admin.setEnabled(true);
            admin.setFailedAttempts(0);
            admin.setLockedUntil(null);
            admin.setTokenInvalidBefore(OffsetDateTime.now());
            platformUserRepository.save(admin);
            refreshTokenStore.revokeAllForUser(admin.getId(), PlatformAuthService.PLATFORM_TENANT_MARKER);
            platformAuditService.record(admin.getId(), PlatformAuditService.ACTOR_SYSTEM,
                    "platform_admin_password_reset", "platform_user", admin.getId(), null);
            log.info("Platform admin password reset (email={})", properties.email());
            return true;
        } catch (Exception e) {
            log.error("Failed to reset platform admin password (email={})", properties.email(), e);
            return false;
        }
    }

    /** One-shot mode ends the JVM here so no later runner (tenant migrations, seeds) starts. */
    void exit(int code) {
        System.exit(SpringApplication.exit(context, () -> code));
    }

    private boolean isConfigured() {
        return notBlank(properties.email()) && notBlank(properties.password());
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
