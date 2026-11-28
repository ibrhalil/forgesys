package com.ibrhalil.forgesys;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Source fitness rules for the main code base.
 *
 * <p>(1) Tenant context (backend/AGENTS.md, RISK-10): only the two sanctioned owners may
 * write the tenant ThreadLocal directly — {@code TenantFilter} (request window) and
 * {@code TenantContextExecutor} (programmatic set-and-restore). A hand-rolled
 * setCurrentTenant/clear pair elsewhere can leak a tenant across pooled threads or wipe the
 * caller's context instead of restoring it.
 *
 * <p>(2) Locale-independent case mapping: a bare {@code toLowerCase()}/{@code toUpperCase()}
 * uses the JVM locale — on a Turkish server "I" becomes dotless "ı", which broke sensitive-field
 * masking ("AUTHORIZATION") and metric tags ("mıgratıon"). Always pass {@code Locale.ROOT}.
 */
class SourceRulesTest {

    private static final Path MAIN = Path.of("src/main/java");
    private static final Set<String> SANCTIONED = Set.of("TenantFilter.java", "TenantContextExecutor.java");

    @Test
    void onlySanctionedOwnersWriteTheTenantThreadLocal() throws IOException {
        List<String> offenders;
        try (Stream<Path> files = Files.walk(MAIN)) {
            offenders = files
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !SANCTIONED.contains(p.getFileName().toString()))
                    .filter(SourceRulesTest::writesTenantContext)
                    .map(p -> MAIN.relativize(p).toString())
                    .toList();
        }
        assertThat(offenders)
                .as("use TenantContextExecutor.inTenantContext / withoutTenantContext instead")
                .isEmpty();
    }

    private static final Pattern BARE_CASE_MAPPING =
            Pattern.compile("\\.to(Lower|Upper)Case\\(\\)|::to(Lower|Upper)Case\\b");

    @Test
    void caseMappingNeverDependsOnTheJvmLocale() throws IOException {
        List<String> offenders;
        try (Stream<Path> files = Files.walk(MAIN)) {
            offenders = files
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> BARE_CASE_MAPPING.matcher(read(p)).find())
                    .map(p -> MAIN.relativize(p).toString())
                    .toList();
        }
        assertThat(offenders).as("pass Locale.ROOT to toLowerCase/toUpperCase").isEmpty();
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean writesTenantContext(Path file) {
        try {
            String source = Files.readString(file);
            return source.contains("TenantContext.setCurrentTenant(") || source.contains("TenantContext.clear(");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
