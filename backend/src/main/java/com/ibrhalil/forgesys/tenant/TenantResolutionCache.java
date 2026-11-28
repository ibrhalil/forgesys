package com.ibrhalil.forgesys.tenant;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Short-TTL subdomain → schema cache for {@link TenantFilter} (one public-schema query per
 * request otherwise). Positive-only: unknown/inactive subdomains always hit the DB, so random
 * hosts cannot grow the map. Staleness bound = TTL on other instances; this instance evicts
 * on status change ({@link #evictAfterCommit}). TTL 0 disables caching.
 */
@Component
public class TenantResolutionCache {

    private record Entry(String schemaName, long expiresAtNanos) {}

    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();
    private final long ttlNanos;
    private final LongSupplier nanoClock;

    @Autowired
    public TenantResolutionCache(@Value("${forgesys.multi-tenancy.resolution-cache-ttl:30s}") Duration ttl) {
        this(ttl, System::nanoTime);
    }

    TenantResolutionCache(Duration ttl, LongSupplier nanoClock) {
        this.ttlNanos = ttl.toNanos();
        this.nanoClock = nanoClock;
    }

    /** Cached schema for the subdomain, else {@code loader} (which must apply the ACTIVE check). */
    public Optional<String> resolve(String subdomain, Function<String, Optional<String>> loader) {
        if (ttlNanos <= 0) {
            return loader.apply(subdomain);
        }
        long now = nanoClock.getAsLong();
        Entry cached = entries.get(subdomain);
        if (cached != null && now - cached.expiresAtNanos() < 0) {
            return Optional.of(cached.schemaName());
        }
        Optional<String> schemaName = loader.apply(subdomain);
        schemaName.ifPresentOrElse(
                schema -> entries.put(subdomain, new Entry(schema, now + ttlNanos)),
                () -> entries.remove(subdomain));
        return schemaName;
    }

    /**
     * Drops the subdomain once the surrounding transaction commits — evicting earlier would
     * let a concurrent request refill the entry from the still-committed old row.
     */
    public void evictAfterCommit(String subdomain) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    entries.remove(subdomain);
                }
            });
        } else {
            entries.remove(subdomain);
        }
    }
}
