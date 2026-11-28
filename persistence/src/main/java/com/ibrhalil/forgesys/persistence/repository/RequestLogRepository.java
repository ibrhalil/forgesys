package com.ibrhalil.forgesys.persistence.repository;

import com.ibrhalil.forgesys.entity.RequestLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Request/trace log entries (tenant schema) — Specification-driven reads, no associations. */
@Repository
public interface RequestLogRepository extends JpaRepository<RequestLog, UUID>, JpaSpecificationExecutor<RequestLog> {

    /** Retention sweep (daily {@code RequestLogPurgeJob}) — uses {@code idx_request_logs_created_at}. */
    @Modifying
    @Query("DELETE FROM RequestLog r WHERE r.createdDate < :cutoff")
    int purgeOlderThan(@Param("cutoff") OffsetDateTime cutoff);
}