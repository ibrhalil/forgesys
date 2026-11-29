package com.ibrhalil.forgesys.tenant;

import com.ibrhalil.forgesys.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** K-67: the platform API answers only on {@code admin.<baseDomain>} when enforced. */
class PlatformHostFilterTest {

    private static final String PLATFORM_PATH = "/api/v1/platform/auth/login";

    private final PlatformHostFilter enforced = new PlatformHostFilter(new ObjectMapper(), true, "forgesys.example.test");

    private record Outcome(boolean reachedController, int status, String body) {
    }

    private Outcome call(PlatformHostFilter filter, String path, String host) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setRequestURI(path);
        if (host != null) {
            request.addHeader("Host", host);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return new Outcome(chain.getRequest() != null, response.getStatus(), response.getContentAsString());
    }

    @Test
    void adminHostReachesThePlatformApi() throws Exception {
        assertThat(call(enforced, PLATFORM_PATH, "admin.forgesys.example.test").reachedController()).isTrue();
    }

    @Test
    void portAndCaseInTheHostHeaderAreIgnored() throws Exception {
        assertThat(call(enforced, PLATFORM_PATH, "ADMIN.Forgesys.Example.test:8443").reachedController()).isTrue();
    }

    @Test
    void bareDomainGetsAPlain404ThatLooksLikeAnUnknownRoute() throws Exception {
        Outcome outcome = call(enforced, PLATFORM_PATH, "forgesys.example.test");

        assertThat(outcome.reachedController()).isFalse();
        assertThat(outcome.status()).isEqualTo(404);
        assertThat(outcome.body()).contains(ErrorCode.RESOURCE_NOT_FOUND.code());
    }

    @Test
    void tenantSubdomainGets404() throws Exception {
        Outcome outcome = call(enforced, PLATFORM_PATH, "acme.forgesys.example.test");

        assertThat(outcome.reachedController()).isFalse();
        assertThat(outcome.status()).isEqualTo(404);
    }

    @Test
    void lookalikeHostsGet404() throws Exception {
        for (String host : new String[]{
                "xadmin.forgesys.example.test",
                "admin.forgesys.example.test.evil.test",
                "admin.evil.test",
                "admin.forgesys.example.test.",
                "127.0.0.1:8080"}) {
            assertThat(call(enforced, PLATFORM_PATH, host).status()).as(host).isEqualTo(404);
        }
    }

    @Test
    void missingHostHeaderGets404() throws Exception {
        assertThat(call(enforced, PLATFORM_PATH, null).status()).isEqualTo(404);
    }

    @Test
    void nonPlatformPathsAreNeverTouched() throws Exception {
        assertThat(call(enforced, "/api/v1/auth/login", "acme.forgesys.example.test").reachedController()).isTrue();
        assertThat(call(enforced, "/api/v1/platformish", "forgesys.example.test").reachedController()).isTrue();
        assertThat(call(enforced, "/", "forgesys.example.test").reachedController()).isTrue();
    }

    @Test
    void notEnforcedLetsEveryHostThrough() throws Exception {
        PlatformHostFilter off = new PlatformHostFilter(new ObjectMapper(), false, "forgesys.example.test");

        assertThat(call(off, PLATFORM_PATH, "forgesys.example.test").reachedController()).isTrue();
        assertThat(call(off, PLATFORM_PATH, "localhost:8080").reachedController()).isTrue();
    }
}
