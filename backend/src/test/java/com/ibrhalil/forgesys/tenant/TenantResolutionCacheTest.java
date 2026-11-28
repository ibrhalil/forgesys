package com.ibrhalil.forgesys.tenant;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tenant resolution cache: a hit inside the TTL skips the DB (one company lookup per TTL
 * instead of per request), misses are never cached, and a status change evicts only after
 * the transaction commits. Each subdomain keeps its own schema — no cross-key bleed.
 */
class TenantResolutionCacheTest {

    private final AtomicLong now = new AtomicLong(1_000);
    private final TenantResolutionCache cache = new TenantResolutionCache(Duration.ofSeconds(30), now::get);

    /** Fake DB lookup: counts calls, resolves from a mutable "table". */
    private static final class Loader implements Function<String, Optional<String>> {
        final AtomicInteger calls = new AtomicInteger();
        Map<String, String> active;

        Loader(Map<String, String> active) {
            this.active = active;
        }

        @Override
        public Optional<String> apply(String subdomain) {
            calls.incrementAndGet();
            return Optional.ofNullable(active.get(subdomain));
        }
    }

    @Test
    void hitWithinTtlSkipsTheLookupAndExpiryReloads() {
        Loader db = new Loader(Map.of("acme", "tenant_acme"));

        assertThat(cache.resolve("acme", db)).contains("tenant_acme");
        assertThat(cache.resolve("acme", db)).contains("tenant_acme");
        assertThat(db.calls).hasValue(1);

        now.addAndGet(Duration.ofSeconds(31).toNanos());
        assertThat(cache.resolve("acme", db)).contains("tenant_acme");
        assertThat(db.calls).hasValue(2);
    }

    @Test
    void unknownOrInactiveSubdomainsAreNeverCached() {
        Loader db = new Loader(Map.of());

        assertThat(cache.resolve("ghost", db)).isEmpty();
        assertThat(cache.resolve("ghost", db)).isEmpty();
        assertThat(db.calls).hasValue(2);
    }

    @Test
    void eachSubdomainResolvesToItsOwnSchema() {
        Loader db = new Loader(Map.of("acme", "tenant_acme", "globex", "tenant_globex"));

        assertThat(cache.resolve("acme", db)).contains("tenant_acme");
        assertThat(cache.resolve("globex", db)).contains("tenant_globex");
        assertThat(cache.resolve("acme", db)).contains("tenant_acme");
        assertThat(cache.resolve("globex", db)).contains("tenant_globex");
    }

    @Test
    void evictionWaitsForCommitThenTheNextRequestSeesTheNewStatus() {
        Loader db = new Loader(Map.of("acme", "tenant_acme"));
        cache.resolve("acme", db);

        TransactionSynchronizationManager.initSynchronization();
        try {
            cache.evictAfterCommit("acme");
            db.active = Map.of(); // company suspended (not yet visible to others pre-commit)
            assertThat(cache.resolve("acme", db)).contains("tenant_acme");

            TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        assertThat(cache.resolve("acme", db)).isEmpty();
    }

    @Test
    void evictionOutsideATransactionIsImmediate() {
        Loader db = new Loader(Map.of("acme", "tenant_acme"));
        cache.resolve("acme", db);

        cache.evictAfterCommit("acme");
        db.active = Map.of();

        assertThat(cache.resolve("acme", db)).isEmpty();
    }

    @Test
    void zeroTtlDisablesCaching() {
        TenantResolutionCache disabled = new TenantResolutionCache(Duration.ZERO, now::get);
        Loader db = new Loader(Map.of("acme", "tenant_acme"));

        disabled.resolve("acme", db);
        disabled.resolve("acme", db);

        assertThat(db.calls).hasValue(2);
    }
}
