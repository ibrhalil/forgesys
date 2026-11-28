package com.ibrhalil.forgesys.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ReadListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Wraps mutating requests on high-risk paths with a cached body and publishes the
 * masked body to {@link AuditRequestContext} BEFORE delegating (order -94, inside
 * the security chain) — consumed by {@code AuditLogAspect} during the request and
 * {@link RequestLogFilter} in its finally.
 * rationale: docs/CODE_NOTES.md (backend/web → RequestBodyCaptureFilter)
 */
@Slf4j
@Component
public class RequestBodyCaptureFilter extends OncePerRequestFilter {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AntPathMatcher pathMatcher = new AntPathMatcher();
    private final Set<String> maskPatterns;
    private final List<String> highRiskPaths;

    public RequestBodyCaptureFilter(
            @Value("${forgesys.audit.mask-patterns:password,token,secret,credential,authorization,apiKey,accessKey,clientSecret}") List<String> maskPatterns,
            @Value("${forgesys.audit.high-risk-paths:/api/v1/users/**,/api/v1/roles/**,/api/v1/groups/**,/api/v1/permissions/**,/api/v1/platform/**,/api/v1/modules/**,/api/v1/custom-apps/**}") List<String> highRiskPaths) {
        this.maskPatterns = maskPatterns.stream()
                .map(pattern -> pattern.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
        this.highRiskPaths = highRiskPaths != null ? highRiskPaths : Collections.emptyList();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return highRiskPaths.stream().noneMatch(pattern -> pathMatcher.match(pattern, path));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        String method = request.getMethod();

        if (!isMutatingMethod(method)) {
            chain.doFilter(request, response);
            return;
        }

        CachedBodyHttpServletRequest wrappedRequest = new CachedBodyHttpServletRequest(request);
        // Publish BEFORE delegating: AuditLogAspect (during the request) and
        // RequestLogFilter (in its finally) both read it from AuditRequestContext.
        String body = wrappedRequest.getBody();
        if (StringUtils.hasText(body)) {
            try {
                AuditRequestContext.setRequestBody(maskSensitiveFields(body));
            } catch (Exception ex) {
                log.debug("Failed to parse/mask request body for {} {}: {}", method, path, ex.toString());
            }
        }
        chain.doFilter(wrappedRequest, response);
    }

    private boolean isMutatingMethod(String method) {
        return "POST".equals(method) || "PUT".equals(method) || "PATCH".equals(method) || "DELETE".equals(method);
    }

    private String maskSensitiveFields(String jsonBody) {
        try {
            @SuppressWarnings("unchecked")
            java.util.Map<String, Object> map = objectMapper.readValue(jsonBody, java.util.Map.class);
            maskMap(map);
            return objectMapper.writeValueAsString(map);
        } catch (Exception ex) {
            log.debug("Failed to mask request body: {}", ex.toString());
            return "[MASKING_FAILED]";
        }
    }

    @SuppressWarnings("unchecked")
    private void maskMap(java.util.Map<String, Object> map) {
        if (map == null) {
            return;
        }
        java.util.List<String> keysToMask = new java.util.ArrayList<>();
        for (java.util.Map.Entry<String, Object> entry : map.entrySet()) {
            // Locale.ROOT: on a tr-TR JVM "AUTHORIZATION" would lower to "authorızatıon" and escape masking.
            String key = entry.getKey().toLowerCase(Locale.ROOT);
            boolean shouldMask = maskPatterns.stream().anyMatch(pattern -> key.contains(pattern));
            if (shouldMask) {
                keysToMask.add(entry.getKey());
            } else {
                Object value = entry.getValue();
                if (value instanceof java.util.Map) {
                    maskMap((java.util.Map<String, Object>) value);
                } else if (value instanceof java.util.List) {
                    for (Object item : (java.util.List<?>) value) {
                        if (item instanceof java.util.Map) {
                            maskMap((java.util.Map<String, Object>) item);
                        }
                    }
                }
            }
        }
        for (String key : keysToMask) {
            map.put(key, "[REDACTED]");
        }
    }

    /** Caches the request body so it can be read multiple times. */
    private static class CachedBodyHttpServletRequest extends HttpServletRequestWrapper {
        private final byte[] cachedBody;

        CachedBodyHttpServletRequest(HttpServletRequest request) throws IOException {
            super(request);
            this.cachedBody = request.getInputStream().readAllBytes();
        }

        @Override
        public ServletInputStream getInputStream() throws IOException {
            return new CachedBodyServletInputStream(cachedBody);
        }

        @Override
        public java.io.BufferedReader getReader() throws IOException {
            return new java.io.BufferedReader(
                    new java.io.InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }

        String getBody() {
            if (cachedBody == null || cachedBody.length == 0) {
                return "";
            }
            try {
                return new String(cachedBody, StandardCharsets.UTF_8.name());
            } catch (UnsupportedEncodingException e) {
                return "";
            }
        }
    }

    private static class CachedBodyServletInputStream extends ServletInputStream {
        private final java.io.ByteArrayInputStream buffer;

        CachedBodyServletInputStream(byte[] body) {
            this.buffer = new java.io.ByteArrayInputStream(body);
        }

        @Override
        public int read() throws IOException {
            return buffer.read();
        }

        @Override
        public boolean isFinished() {
            return buffer.available() == 0;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setReadListener(ReadListener readListener) {
            // Not used
        }
    }
}