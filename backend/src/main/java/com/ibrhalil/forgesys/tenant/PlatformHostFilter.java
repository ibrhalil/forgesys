package com.ibrhalil.forgesys.tenant;

import com.ibrhalil.forgesys.dto.SubdomainRules;
import com.ibrhalil.forgesys.exception.ApiErrorFactory;
import com.ibrhalil.forgesys.exception.ApiErrorResponse;
import com.ibrhalil.forgesys.exception.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Locale;

/**
 * K-67: the platform API is served ONLY on {@code admin.<baseDomain>} when enforced
 * (prod). Any other host — bare domain, tenant subdomain, IP — gets the same 404 as an unknown
 * route, so a wrong host reveals nothing about a platform login (no 401/403 oracle). Runs before
 * the security chain; not enforced in dev/IDE, which talks to {@code localhost:8080} directly.
 */
public class PlatformHostFilter extends OncePerRequestFilter {

    private static final String PLATFORM_API_PREFIX = "/api/v1/platform/";

    private final ObjectMapper objectMapper;
    private final boolean enforced;
    private final String platformHost;

    public PlatformHostFilter(ObjectMapper objectMapper, boolean enforced, String baseDomain) {
        this.objectMapper = objectMapper;
        this.enforced = enforced;
        this.platformHost = SubdomainRules.PLATFORM_SUBDOMAIN + "." + baseDomain.toLowerCase(Locale.ROOT);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !enforced || !request.getRequestURI().startsWith(PLATFORM_API_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws IOException, ServletException {
        if (platformHost.equals(hostname(request.getHeader("Host")))) {
            chain.doFilter(request, response);
            return;
        }
        ApiErrorResponse body = ApiErrorFactory.of(ErrorCode.RESOURCE_NOT_FOUND, request.getRequestURI());
        response.setStatus(HttpStatus.NOT_FOUND.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), body);
    }

    private static String hostname(String hostHeader) {
        return hostHeader == null ? "" : hostHeader.split(":")[0].toLowerCase(Locale.ROOT);
    }
}
