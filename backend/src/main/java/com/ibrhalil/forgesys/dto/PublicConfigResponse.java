package com.ibrhalil.forgesys.dto;

/**
 * Public, unauthenticated deployment facts the SPA needs before any tenant is known
 * (K-62): {@code baseDomain} lets the login/verify pages tell the bare host from a tenant
 * subdomain and send users to {@code <tenant>.<baseDomain>}, where tenant resolution and
 * the session cookies live.
 */
public record PublicConfigResponse(String baseDomain) {
}
