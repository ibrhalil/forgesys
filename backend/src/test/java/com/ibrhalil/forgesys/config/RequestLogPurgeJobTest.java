package com.ibrhalil.forgesys.config;

import com.ibrhalil.forgesys.common.tenant.TenantContext;
import com.ibrhalil.forgesys.entity.CompanyStatus;
import com.ibrhalil.forgesys.persistence.repository.CompanyRepository;
import com.ibrhalil.forgesys.service.RequestLogService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * K-19 amend: the request-log retention sweep visits every tenant schema inside a
 * set-and-restore TenantContext window, with a cutoff {@code retention days} in the past
 * and per-tenant failure isolation. Pure unit test — cron wiring is Spring plumbing.
 */
@ExtendWith(MockitoExtension.class)
class RequestLogPurgeJobTest {

    @Mock private RequestLogService requestLogService;
    @Mock private CompanyRepository companyRepository;

    private RequestLogPurgeJob job;

    @BeforeEach
    void setUp() {
        job = new RequestLogPurgeJob(requestLogService, companyRepository);
        ReflectionTestUtils.setField(job, "retentionDays", 90L);
    }

    @AfterEach
    void cleanTenantContext() {
        TenantContext.clear();
    }

    @Test
    void purgesEveryTenantInItsOwnSchemaWithNinetyDayCutoff() {
        when(companyRepository.findAllTenantSchemas()).thenReturn(List.of(tenant("tenant_a"), tenant("tenant_b")));
        List<String> schemasSeen = new ArrayList<>();
        when(requestLogService.purgeOlderThanForCurrentTenant(any(OffsetDateTime.class))).thenAnswer(inv -> {
            schemasSeen.add(TenantContext.getCurrentTenant().orElse(null));
            return 2;
        });

        job.purgeExpiredRequestLogs();

        assertThat(schemasSeen).containsExactly("tenant_a", "tenant_b");
        ArgumentCaptor<OffsetDateTime> cutoff = ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(requestLogService, times(2)).purgeOlderThanForCurrentTenant(cutoff.capture());
        assertThat(cutoff.getValue())
                .isCloseTo(OffsetDateTime.now(ZoneOffset.UTC).minusDays(90), within(Duration.ofSeconds(5)));
        // The TenantContext window closes after the sweep — no ThreadLocal leak.
        assertThat(TenantContext.getCurrentTenant()).isEmpty();
    }

    @Test
    void oneBrokenTenantDoesNotBlockTheOthers() {
        when(companyRepository.findAllTenantSchemas()).thenReturn(List.of(tenant("tenant_a"), tenant("tenant_b")));
        when(requestLogService.purgeOlderThanForCurrentTenant(any(OffsetDateTime.class)))
                .thenThrow(new RuntimeException("schema gone"))
                .thenReturn(1);

        job.purgeExpiredRequestLogs();

        verify(requestLogService, times(2)).purgeOlderThanForCurrentTenant(any());
        assertThat(TenantContext.getCurrentTenant()).isEmpty();
    }

    private CompanyRepository.TenantSchemaView tenant(String schemaName) {
        return new CompanyRepository.TenantSchemaView() {
            @Override public UUID getId() { return UUID.randomUUID(); }
            @Override public String getSchemaName() { return schemaName; }
            @Override public CompanyStatus getStatus() { return CompanyStatus.ACTIVE; }
        };
    }
}
