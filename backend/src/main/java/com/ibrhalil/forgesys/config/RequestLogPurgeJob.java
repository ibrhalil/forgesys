package com.ibrhalil.forgesys.config;

import com.ibrhalil.forgesys.persistence.repository.CompanyRepository;
import com.ibrhalil.forgesys.service.RequestLogService;
import com.ibrhalil.forgesys.tenant.TenantContextExecutor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * K-19 amend: daily 03:30 UTC retention sweep of {@code t_request_logs} — rows older than
 * {@code request-log-retention-days} are deleted per tenant (set-and-restore iteration,
 * per-tenant try/catch). Audit/login-history tables are append-only and NOT touched.
 */
@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
public class RequestLogPurgeJob {

    private final RequestLogService requestLogService;
    private final CompanyRepository companyRepository;

    @Value("${forgesys.audit.request-log-retention-days:90}")
    private long retentionDays;

    @Scheduled(cron = "0 30 3 * * *", zone = "UTC")
    public void purgeExpiredRequestLogs() {
        OffsetDateTime cutoff = OffsetDateTime.now(ZoneOffset.UTC).minusDays(retentionDays);
        for (CompanyRepository.TenantSchemaView tenant : companyRepository.findAllTenantSchemas()) {
            try {
                TenantContextExecutor.inTenantContext(tenant.getSchemaName(), () -> {
                    int purged = requestLogService.purgeOlderThanForCurrentTenant(cutoff);
                    if (purged > 0) {
                        log.info("Purged {} request logs older than {} for tenant {}", purged, cutoff, tenant.getSchemaName());
                    }
                });
            } catch (Exception e) {
                log.error("Request log purge failed for tenant {}", tenant.getSchemaName(), e);
            }
        }
    }
}
