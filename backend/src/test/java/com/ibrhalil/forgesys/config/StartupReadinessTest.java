package com.ibrhalil.forgesys.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.ActiveProfiles;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * RISK-37 premise behind the K-62 traffic gate: the per-tenant startup passes are
 * {@code ApplicationRunner}s, and readiness stays REFUSING_TRAFFIC until every runner has
 * finished. The prod healthcheck + Traefik probe {@code /actuator/health/readiness}, so no
 * request reaches a tenant whose schema is still being migrated.
 */
@SpringBootTest
@ActiveProfiles("test")
class StartupReadinessTest {

    static final AtomicReference<ReadinessState> DURING_RUNNER = new AtomicReference<>();

    @TestConfiguration
    static class ProbeRunner {
        @Bean
        ApplicationRunner readinessProbeRunner(ApplicationAvailability availability) {
            return args -> DURING_RUNNER.set(availability.getReadinessState());
        }
    }

    @Autowired
    private ApplicationAvailability availability;

    @Test
    void refusesTrafficWhileRunnersRunAndAcceptsAfterwards() {
        assertThat(DURING_RUNNER.get()).isEqualTo(ReadinessState.REFUSING_TRAFFIC);
        assertThat(availability.getReadinessState()).isEqualTo(ReadinessState.ACCEPTING_TRAFFIC);
    }
}
