package com.ibrhalil.forgesys.tenant;

import com.ibrhalil.forgesys.entity.Company;
import com.ibrhalil.forgesys.entity.CompanyStatus;
import com.ibrhalil.forgesys.persistence.repository.CompanyRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * K-64: the uniform answer hides unknown subdomains from the caller, so the operator signal
 * must exist — a WARN line + {@code forgesys.tenant.unresolved.requests} counter per API call,
 * nothing for SPA assets or resolved tenants.
 */
@ExtendWith(OutputCaptureExtension.class)
class TenantFilterProbeSignalTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private TenantFilter filter;

    @BeforeEach
    void setUp() {
        CompanyRepository companies = mock(CompanyRepository.class);
        when(companies.findBySubdomain(anyString())).thenReturn(Optional.empty());
        Company real = new Company();
        real.setSubdomain("realco");
        real.setSchemaName("tenant_realco");
        real.setStatus(CompanyStatus.ACTIVE);
        when(companies.findBySubdomain("realco")).thenReturn(Optional.of(real));
        filter = new TenantFilter(companies, new TenantResolutionCache(Duration.ofSeconds(30)),
                new ObjectMapper(), registry, "localhost", "prod");
    }

    @Test
    void apiCallsOnUnknownSubdomainAreCountedAndLogged(CapturedOutput output) throws Exception {
        run("POST", "/api/v1/auth/login", "ghostco.localhost");
        run("POST", "/api/v1/auth/login", "ghostco.localhost");
        run("GET", "/api/v1/users/me", "ghostco.localhost");

        assertThat(count("login")).isEqualTo(2);
        assertThat(count("other")).isEqualTo(1);
        assertThat(output).contains("unresolved tenant subdomain: subdomain=ghostco endpoint=login");
    }

    @Test
    void spaAssetsAndResolvedTenantsAreNotSignals(CapturedOutput output) throws Exception {
        run("GET", "/login", "ghostco.localhost");
        run("GET", "/assets/index.js", "ghostco.localhost");
        run("POST", "/api/v1/auth/login", "realco.localhost");

        assertThat(count("login") + count("other")).isZero();
        assertThat(output).doesNotContain("unresolved tenant subdomain");
    }

    @Test
    void attackerChosenSubdomainIsTruncatedInTheLog(CapturedOutput output) throws Exception {
        String longLabel = "a".repeat(200);
        run("POST", "/api/v1/auth/login", longLabel + ".localhost");

        assertThat(output).contains("subdomain=" + "a".repeat(63) + " ");
        assertThat(output).doesNotContain("a".repeat(64));
    }

    private void run(String method, String path, String host) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.addHeader("Host", host);
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
    }

    private double count(String endpoint) {
        return registry.get("forgesys.tenant.unresolved.requests").tag("endpoint", endpoint).counter().count();
    }
}
