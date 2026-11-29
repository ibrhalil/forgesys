package com.ibrhalil.forgesys.config;

import com.ibrhalil.forgesys.entity.PlatformUser;
import com.ibrhalil.forgesys.entity.PlatformUserType;
import com.ibrhalil.forgesys.persistence.repository.PlatformUserRepository;
import com.ibrhalil.forgesys.security.refresh.IssuedRefresh;
import com.ibrhalil.forgesys.security.refresh.RefreshTokenStore;
import com.ibrhalil.forgesys.service.PlatformAuditService;
import com.ibrhalil.forgesys.service.PlatformAuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * K-62 amend 5: the one-shot platform admin password reset (and that a normal start still
 * leaves an existing admin alone). The runner is {@code !test}-profiled, so it is built by hand
 * with the real beans; {@code exit} is captured instead of ending the test JVM.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class PlatformAdminBootstrapRunnerTest {

    private static final String EMAIL = "root@reset.test";
    private static final String OLD_PASSWORD = "old-password-123";
    private static final String NEW_PASSWORD = "brand-new-password-456";

    @Autowired
    PlatformUserRepository repository;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    PlatformAuditService auditService;

    @Autowired
    RefreshTokenStore refreshTokenStore;

    @Autowired
    ApplicationContext context;

    private static class CapturingRunner extends PlatformAdminBootstrapRunner {
        Integer exitCode;

        CapturingRunner(PlatformAdminBootstrapProperties properties, PlatformUserRepository repository,
                        PasswordEncoder encoder, PlatformAuditService audit, RefreshTokenStore store,
                        ApplicationContext context) {
            super(properties, repository, encoder, audit, store, context);
        }

        @Override
        void exit(int code) {
            exitCode = code;
        }
    }

    private CapturingRunner runner(boolean reset, String email, String password) {
        return new CapturingRunner(
                new PlatformAdminBootstrapProperties(true, email, password, "Platform Admin", reset),
                repository, passwordEncoder, auditService, refreshTokenStore, context);
    }

    private PlatformUser seedAdmin() {
        PlatformUser admin = new PlatformUser();
        admin.setEmail(EMAIL);
        admin.setDisplayName("Root");
        admin.setUserType(PlatformUserType.HUMAN);
        admin.setPasswordHash(passwordEncoder.encode(OLD_PASSWORD));
        admin.setEnabled(true);
        return repository.saveAndFlush(admin);
    }

    @Test
    void resetSetsNewPasswordUnlocksReenablesAndExitsZero() {
        PlatformUser admin = seedAdmin();
        admin.setEnabled(false);
        admin.setFailedAttempts(5);
        admin.setLockedUntil(OffsetDateTime.now().plusMinutes(30));
        repository.saveAndFlush(admin);

        CapturingRunner runner = runner(true, EMAIL, NEW_PASSWORD);
        runner.run(null);

        PlatformUser reloaded = repository.findByEmail(EMAIL).orElseThrow();
        assertThat(runner.exitCode).isZero();
        assertThat(passwordEncoder.matches(NEW_PASSWORD, reloaded.getPasswordHash())).isTrue();
        assertThat(passwordEncoder.matches(OLD_PASSWORD, reloaded.getPasswordHash())).isFalse();
        assertThat(reloaded.isEnabled()).isTrue();
        assertThat(reloaded.getFailedAttempts()).isZero();
        assertThat(reloaded.getLockedUntil()).isNull();
        assertThat(reloaded.getTokenInvalidBefore()).isNotNull();
    }

    @Test
    void resetEndsExistingRefreshSessions() {
        PlatformUser admin = seedAdmin();
        IssuedRefresh issued = refreshTokenStore.issue(
                admin.getId(), EMAIL, PlatformAuthService.PLATFORM_TENANT_MARKER, null, null);
        assertThat(refreshTokenStore.activeSessionFor(issued.token())).isPresent();

        runner(true, EMAIL, NEW_PASSWORD).run(null);

        assertThat(refreshTokenStore.activeSessionFor(issued.token())).isEmpty();
    }

    @Test
    void tooShortPasswordIsRefusedAndNothingChanges() {
        seedAdmin();

        CapturingRunner runner = runner(true, EMAIL, "short-pass");
        runner.run(null);

        PlatformUser reloaded = repository.findByEmail(EMAIL).orElseThrow();
        assertThat(runner.exitCode).isEqualTo(1);
        assertThat(passwordEncoder.matches(OLD_PASSWORD, reloaded.getPasswordHash())).isTrue();
    }

    @Test
    void blankPasswordIsRefused() {
        seedAdmin();

        CapturingRunner runner = runner(true, EMAIL, " ");
        runner.run(null);

        assertThat(runner.exitCode).isEqualTo(1);
    }

    @Test
    void unknownEmailExitsOneWithoutCreatingAnything() {
        CapturingRunner runner = runner(true, "ghost@reset.test", NEW_PASSWORD);
        runner.run(null);

        assertThat(runner.exitCode).isEqualTo(1);
        assertThat(repository.existsByEmail("ghost@reset.test")).isFalse();
    }

    @Test
    void serviceAccountIsNotResettable() {
        PlatformUser service = new PlatformUser();
        service.setEmail("agent@reset.test");
        service.setDisplayName("Agent");
        service.setUserType(PlatformUserType.SERVICE);
        service.setEnabled(true);
        repository.saveAndFlush(service);

        CapturingRunner runner = runner(true, "agent@reset.test", NEW_PASSWORD);
        runner.run(null);

        assertThat(runner.exitCode).isEqualTo(1);
        assertThat(repository.findByEmail("agent@reset.test").orElseThrow().getPasswordHash()).isNull();
    }

    @Test
    void normalStartNeitherExitsNorTouchesAnExistingAdmin() {
        seedAdmin();

        CapturingRunner runner = runner(false, EMAIL, NEW_PASSWORD);
        runner.run(null);

        PlatformUser reloaded = repository.findByEmail(EMAIL).orElseThrow();
        assertThat(runner.exitCode).isNull();
        assertThat(passwordEncoder.matches(OLD_PASSWORD, reloaded.getPasswordHash())).isTrue();
    }
}
