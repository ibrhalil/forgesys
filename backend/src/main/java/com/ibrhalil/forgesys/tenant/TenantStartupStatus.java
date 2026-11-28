package com.ibrhalil.forgesys.tenant;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * RISK-37: tenant schemas whose startup pass failed on this instance, per step. The runners
 * deliberately swallow per-tenant errors (one broken schema must not keep every other tenant
 * offline) — this record turns that silent drift into a metric and a one-line summary log.
 */
@Slf4j
@Component
public class TenantStartupStatus {

    public enum Step { MIGRATION, MODULE_SYNC, RBAC_SEED }

    private final Map<Step, Set<String>> failed = new EnumMap<>(Step.class);

    public TenantStartupStatus() {
        for (Step step : Step.values()) {
            failed.put(step, ConcurrentHashMap.newKeySet());
        }
    }

    public void recordFailure(Step step, String tenant) {
        failed.get(step).add(tenant);
    }

    public int failedCount(Step step) {
        return failed.get(step).size();
    }

    public Set<String> failedTenants(Step step) {
        return Collections.unmodifiableSet(new TreeSet<>(failed.get(step)));
    }

    /** One greppable line per step: WARN with the failed tenants, INFO when all succeeded. */
    public void logSummary(Step step, int attempted) {
        int failures = failedCount(step);
        if (failures == 0) {
            log.info("Tenant startup {}: {} tenant(s) ok", step, attempted);
        } else {
            log.warn("Tenant startup {}: {} of {} tenant(s) FAILED — still on the previous state: {}",
                    step, failures, attempted, failedTenants(step));
        }
    }
}
