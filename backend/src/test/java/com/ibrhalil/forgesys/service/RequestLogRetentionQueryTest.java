package com.ibrhalil.forgesys.service;

import com.ibrhalil.forgesys.entity.RequestLog;
import com.ibrhalil.forgesys.persistence.repository.RequestLogRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * K-19 amend: the retention DELETE removes only rows older than the cutoff (H2 shares the
 * {@code PUBLIC} schema as the test tenant — TenantContext unset resolves to "public").
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RequestLogRetentionQueryTest {

    @Autowired private RequestLogService requestLogService;
    @Autowired private RequestLogRepository requestLogRepository;
    @Autowired private EntityManager entityManager;

    @Test
    void deletesOnlyRowsOlderThanTheCutoff() {
        String run = UUID.randomUUID().toString();
        RequestLog old = requestLogRepository.saveAndFlush(entry("old-" + run));
        RequestLog fresh = requestLogRepository.saveAndFlush(entry("fresh-" + run));
        // Auditing stamps created_at = now; backdate one row past the retention window. Native
        // query on the JPA connection — JdbcTemplate would not join the multi-tenant session's tx.
        entityManager.createNativeQuery("UPDATE t_request_logs SET created_at = :ts WHERE id = :id")
                .setParameter("ts", OffsetDateTime.now(ZoneOffset.UTC).minusDays(100))
                .setParameter("id", old.getId())
                .executeUpdate();

        int purged = requestLogService.purgeOlderThanForCurrentTenant(OffsetDateTime.now(ZoneOffset.UTC).minusDays(90));
        entityManager.clear(); // bulk DELETE bypasses the L1 cache

        assertThat(purged).isGreaterThanOrEqualTo(1);
        assertThat(requestLogRepository.findById(old.getId())).isEmpty();
        assertThat(requestLogRepository.findById(fresh.getId())).isPresent();
    }

    private static RequestLog entry(String traceId) {
        RequestLog log = new RequestLog();
        log.setTraceId(traceId);
        log.setMethod("GET");
        log.setPath("/api/v1/users");
        log.setStatus(200);
        log.setDurationMs(1L);
        return log;
    }
}
