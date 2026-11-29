package com.ibrhalil.forgesys.dto;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shared subdomain validation rules (K-21) — single source for
 * {@link CompanyRegisterRequest} and {@code SubdomainSuggestionService} so the
 * two cannot drift.
 */
public final class SubdomainRules {

    /** 1-100 chars: lowercase alphanumeric and hyphens, not starting/ending with a hyphen. */
    public static final String REGEX = "^[a-z0-9](?:[a-z0-9-]{0,98}[a-z0-9])?$";

    public static final Pattern PATTERN = Pattern.compile(REGEX);

    public static final int MAX_LENGTH = 100;

    /** Platform console host label (`admin.<BASE_DOMAIN>`); mirrored in frontend `lib/tenantHost.ts`. */
    public static final String PLATFORM_SUBDOMAIN = "admin";

    /** Labels no tenant may take: the platform console host and common infrastructure names. */
    public static final Set<String> RESERVED = Set.of(
            PLATFORM_SUBDOMAIN, "www", "api", "mail", "app", "static", "assets");

    private SubdomainRules() {
    }

    public static boolean isReserved(String subdomain) {
        return subdomain != null && RESERVED.contains(subdomain);
    }
}
