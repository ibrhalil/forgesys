package com.ibrhalil.forgesys.config;

import com.ibrhalil.forgesys.persistence.repository.CompanyRepository;
import com.ibrhalil.forgesys.service.TenantMigrationSupport;
import com.ibrhalil.forgesys.tenant.TenantStartupStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
@Profile("!test")
@RequiredArgsConstructor
@Order(2)
public class TenantMigrationRunner implements ApplicationRunner {

    private final CompanyRepository companyRepository;
    private final TenantMigrationSupport tenantMigrationSupport;
    private final TenantStartupStatus startupStatus;

    @Override
    public void run(ApplicationArguments args) {
        List<CompanyRepository.TenantSchemaView> tenants = companyRepository.findAllTenantSchemas();
        if (tenants.isEmpty()) {
            log.info("No tenants found, skipping tenant migration");
            return;
        }
        log.info("Migrating {} tenant schema(s) at startup", tenants.size());
        for (CompanyRepository.TenantSchemaView tenant : tenants) {
            String schemaName = tenant.getSchemaName();
            if (schemaName == null || schemaName.isBlank()) {
                log.warn("Skipping tenant with blank schema name: id={}", tenant.getId());
                continue;
            }
            try {
                tenantMigrationSupport.migrateSchema(schemaName);
            } catch (Exception e) {
                log.error("Failed to migrate tenant schema: {}", schemaName, e);
                startupStatus.recordFailure(TenantStartupStatus.Step.MIGRATION, schemaName);
            }
        }
        startupStatus.logSummary(TenantStartupStatus.Step.MIGRATION, tenants.size());
    }
}
