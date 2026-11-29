package com.ibrhalil.forgesys.tenant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/** The {@code SecurityConfig} registration reads the property + base domain and sits before the security chain. */
@SpringBootTest(properties = {
        "forgesys.multi-tenancy.platform-host-only=true",
        "forgesys.multi-tenancy.base-domain=wired.example.test"})
@ActiveProfiles("test")
class PlatformHostFilterWiringTest {

    @Autowired
    FilterRegistrationBean<PlatformHostFilter> registration;

    private int statusFor(String host) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/platform/me");
        request.setRequestURI("/api/v1/platform/me");
        request.addHeader("Host", host);
        MockHttpServletResponse response = new MockHttpServletResponse();
        registration.getFilter().doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void registeredBeforeTheSecurityChain() {
        assertThat(registration.getOrder()).isLessThan(-100);
    }

    @Test
    void enforcesTheConfiguredAdminHost() throws Exception {
        assertThat(statusFor("wired.example.test")).isEqualTo(404);
        assertThat(statusFor("acme.wired.example.test")).isEqualTo(404);
        assertThat(statusFor("admin.wired.example.test")).isEqualTo(200);
    }
}
