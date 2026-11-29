package com.ibrhalil.forgesys.tenant;

import com.ibrhalil.forgesys.common.exception.TenantNotFoundException;
import com.ibrhalil.forgesys.common.tenant.TenantContext;
import com.ibrhalil.forgesys.entity.Company;
import com.ibrhalil.forgesys.entity.CompanyStatus;
import com.ibrhalil.forgesys.exception.ApiErrorFactory;
import com.ibrhalil.forgesys.exception.ApiErrorResponse;
import com.ibrhalil.forgesys.exception.ErrorCode;
import com.ibrhalil.forgesys.persistence.repository.CompanyRepository;
import com.ibrhalil.forgesys.web.RequestContext;
import com.ibrhalil.forgesys.web.RequestMeta;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Locale;
import java.util.Optional;

@Component
public class TenantFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(TenantFilter.class);
    private static final String TENANT_HEADER = "X-Tenant-ID";
    private static final String LOGIN_PATH = "/api/v1/auth/login";
    private static final int MAX_LOGGED_SUBDOMAIN = 63; // DNS label limit — the value is attacker-chosen

    /**
     * Host subdomain that matched no ACTIVE company. The request continues tenant-less and the
     * tenant auth endpoints answer as if no such user exists — no tenant enumeration (K-64).
     */
    public static final String UNRESOLVED_SUBDOMAIN_ATTRIBUTE = TenantFilter.class.getName() + ".unresolvedSubdomain";

    public static boolean isUnresolvedSubdomain(HttpServletRequest request) {
        return request.getAttribute(UNRESOLVED_SUBDOMAIN_ATTRIBUTE) != null;
    }

    private final CompanyRepository companyRepository;
    private final TenantResolutionCache resolutionCache;
    private final ObjectMapper objectMapper;
    private final String baseDomain;
    private final boolean isDevProfile;
    private final Counter unresolvedLoginRequests;
    private final Counter unresolvedOtherRequests;

    public TenantFilter(CompanyRepository companyRepository,
                        TenantResolutionCache resolutionCache,
                        ObjectMapper objectMapper,
                        MeterRegistry meterRegistry,
                        @Value("${forgesys.multi-tenancy.base-domain:localhost}") String baseDomain,
                        @Value("${spring.profiles.active:dev}") String activeProfiles) {
        this.companyRepository = companyRepository;
        this.resolutionCache = resolutionCache;
        this.objectMapper = objectMapper;
        this.baseDomain = baseDomain;
        this.isDevProfile = activeProfiles.contains("dev");
        this.unresolvedLoginRequests = unresolvedCounter(meterRegistry, "login");
        this.unresolvedOtherRequests = unresolvedCounter(meterRegistry, "other");
    }

    private static Counter unresolvedCounter(MeterRegistry registry, String endpoint) {
        return Counter.builder("forgesys.tenant.unresolved.requests")
                .tag("endpoint", endpoint)
                .description("API requests on a subdomain with no ACTIVE tenant (K-64 — probing signal)")
                .register(registry);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        // Tenant-agnostic surfaces: tenant-creation endpoints, the platform API (K-50 —
        // global identities, no company resolution) and actuator. Login and /me ARE
        // tenant-specific and go through normal subdomain resolution.
        return path.startsWith("/api/v1/auth/company/")
                || path.startsWith("/api/v1/platform/")
                || path.startsWith("/actuator/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws IOException, ServletException {
        try {
            String schemaName = resolveTenantSchema(request);
            if (schemaName != null) {
                TenantContext.setCurrentTenant(schemaName);
            }
        } catch (TenantNotFoundException ex) {
            sendErrorResponse(response, request, ex.getMessage());
            return;
        }
        try {
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }

    private String resolveTenantSchema(HttpServletRequest request) {
        String subdomain = extractSubdomain(request.getHeader("Host"));
        if (StringUtils.hasText(subdomain)) {
            Optional<String> schema = resolveBySubdomain(subdomain);
            if (schema.isEmpty()) {
                request.setAttribute(UNRESOLVED_SUBDOMAIN_ATTRIBUTE, subdomain);
                recordUnresolved(request, subdomain);
            }
            return schema.orElse(null);
        }
        if (isDevProfile) {
            String headerTenant = request.getHeader(TENANT_HEADER);
            if (StringUtils.hasText(headerTenant)) {
                // Dev-only header: a clear 400 beats the uniform answer for local tooling.
                return resolveBySubdomain(headerTenant).orElseThrow(() -> new TenantNotFoundException(
                        "Tenant not found or inactive for subdomain: " + headerTenant));
            }
        }
        return null;
    }

    /**
     * K-64: the uniform answer hides the probe from the caller, not from us — every API call on
     * an unknown subdomain is a WARN line + counter (alert ForgeSysTenantProbeSpike). SPA
     * assets are skipped (one page view = many files); its API calls are counted instead.
     */
    private void recordUnresolved(HttpServletRequest request, String subdomain) {
        String path = request.getRequestURI();
        if (!path.startsWith("/api/")) {
            return;
        }
        boolean login = LOGIN_PATH.equals(path);
        (login ? unresolvedLoginRequests : unresolvedOtherRequests).increment();
        log.warn("Request on unresolved tenant subdomain: subdomain={} endpoint={} method={} path={} clientIp={}",
                subdomain.length() > MAX_LOGGED_SUBDOMAIN ? subdomain.substring(0, MAX_LOGGED_SUBDOMAIN) : subdomain,
                login ? "login" : "other", request.getMethod(), path,
                RequestContext.current().map(RequestMeta::clientIp).orElse("unknown"));
    }

    private String extractSubdomain(String host) {
        if (host == null || host.isBlank()) {
            return null;
        }
        String hostname = host.split(":")[0].toLowerCase(Locale.ROOT);
        if ("localhost".equals(baseDomain) && hostname.endsWith(".localhost")) {
            return hostname.substring(0, hostname.length() - ".localhost".length());
        }
        if (hostname.endsWith("." + baseDomain)) {
            return hostname.substring(0, hostname.length() - ("." + baseDomain).length());
        }
        return null;
    }

    private Optional<String> resolveBySubdomain(String subdomain) {
        return resolutionCache.resolve(subdomain, key -> companyRepository.findBySubdomain(key)
                .filter(company -> company.getStatus() == CompanyStatus.ACTIVE)
                .map(Company::getSchemaName));
    }

    private void sendErrorResponse(HttpServletResponse response, HttpServletRequest request, String message) throws IOException {
        ApiErrorResponse body = ApiErrorFactory.of(
                ErrorCode.TENANT_NOT_FOUND,
                message,
                request.getRequestURI()
        );
        response.setStatus(HttpStatus.BAD_REQUEST.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), body);
    }
}
