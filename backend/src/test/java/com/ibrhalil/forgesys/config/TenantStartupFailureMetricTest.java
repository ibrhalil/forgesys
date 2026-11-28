package com.ibrhalil.forgesys.config;

import com.ibrhalil.forgesys.tenant.TenantStartupStatus;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/** RISK-37: swallowed per-tenant startup failures surface as a per-step gauge (alert on > 0). */
class TenantStartupFailureMetricTest {

    @Test
    void exposesFailedTenantCountPerStep() {
        TenantStartupStatus status = new TenantStartupStatus();
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        new TenantMetrics().tenantStartupFailureGauges(status).bindTo(registry);

        status.recordFailure(TenantStartupStatus.Step.MIGRATION, "tenant_a");
        status.recordFailure(TenantStartupStatus.Step.MIGRATION, "tenant_b");
        status.recordFailure(TenantStartupStatus.Step.MIGRATION, "tenant_a"); // same schema counts once

        assertThat(registry.get("forgesys.tenants.startup.failed").tag("step", "migration").gauge().value()).isEqualTo(2.0);
        assertThat(registry.get("forgesys.tenants.startup.failed").tag("step", "module_sync").gauge().value()).isZero();
        assertThat(registry.get("forgesys.tenants.startup.failed").tag("step", "rbac_seed").gauge().value()).isZero();
    }

    @Test
    void stepTagsAreLocaleIndependent() {
        // Surefire pins an English JVM locale; prod servers may run Turkish, where
        // "MIGRATION".toLowerCase() is "mıgratıon" and the alert rule would never match.
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            SimpleMeterRegistry registry = new SimpleMeterRegistry();
            new TenantMetrics().tenantStartupFailureGauges(new TenantStartupStatus()).bindTo(registry);
            assertThat(registry.find("forgesys.tenants.startup.failed").tag("step", "migration").gauge()).isNotNull();
        } finally {
            Locale.setDefault(previous);
        }
    }
}
