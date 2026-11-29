package com.ibrhalil.forgesys.controller;

import com.ibrhalil.forgesys.entity.Company;
import com.ibrhalil.forgesys.entity.CompanyStatus;
import com.ibrhalil.forgesys.tenant.TenantFilter;
import com.ibrhalil.forgesys.web.RequestMetadataFilter;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * K-64: an unknown or inactive subdomain must be indistinguishable from a real tenant that
 * has no such user/token — same status, code and message on every anonymous tenant endpoint
 * (incl. malformed input), and the SPA still loads. Drives the real filter order on H2.
 */
@SpringBootTest
@ActiveProfiles("test")
@org.springframework.transaction.annotation.Transactional
class UnknownTenantNoEnumerationTest extends AbstractRbacWebTest {

    private static final String REAL_HOST = "realco.localhost";
    private static final String SUSPENDED_HOST = "frozenco.localhost";

    @Autowired private RequestMetadataFilter requestMetadataFilter;
    @Autowired private TenantFilter tenantFilter;
    @Autowired private ObjectMapper objectMapper;

    private MockMvc chainMvc;

    @BeforeEach
    void buildChainAndCompanies() {
        Filter securityFilter = (Filter) context.getBean("springSecurityFilterChain");
        chainMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(requestMetadataFilter, tenantFilter, securityFilter)
                .build();
        // H2 convention: the real tenant's schema is PUBLIC (see RequestLogFilterChainTest).
        persistCompany("realco", "public", CompanyStatus.ACTIVE);
        persistCompany("frozenco", "tenant_frozenco", CompanyStatus.SUSPENDED);
    }

    static List<Function<String, RequestBuilder>> anonymousRequests() {
        return List.of(
                host -> json(post("/api/v1/auth/login"), host, "{\"email\":\"nobody@x.test\",\"password\":\"Wrong123!\"}"),
                host -> json(post("/api/v1/auth/login"), host, "{}"),
                host -> json(post("/api/v1/auth/forgot-password"), host, "{\"email\":\"nobody@x.test\"}"),
                host -> json(post("/api/v1/auth/forgot-password"), host, "{\"email\":\"not-an-email\"}"),
                host -> json(post("/api/v1/auth/verify-email"), host, "{\"token\":\"bogus\"}"),
                host -> json(post("/api/v1/auth/reset-password"), host, "{\"token\":\"bogus\",\"newPassword\":\"Passw0rd!x\"}"),
                host -> json(post("/api/v1/auth/reset-password"), host, "{\"token\":\"bogus\",\"newPassword\":\"short\"}"),
                host -> get("/api/v1/users/me").header("Host", host));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ghostco.localhost", SUSPENDED_HOST})
    void unknownSubdomainAnswersExactlyLikeRealTenant(String probeHost) throws Exception {
        for (Function<String, RequestBuilder> request : anonymousRequests()) {
            MvcResult realResult = chainMvc.perform(request.apply(REAL_HOST)).andReturn();
            MvcResult probeResult = chainMvc.perform(request.apply(probeHost)).andReturn();
            // Guard against a vacuous pass: the real host must resolve, the probe must not.
            assertThat(TenantFilter.isUnresolvedSubdomain(realResult.getRequest())).isFalse();
            assertThat(TenantFilter.isUnresolvedSubdomain(probeResult.getRequest())).isTrue();
            MockHttpServletResponse real = realResult.getResponse();
            MockHttpServletResponse probe = probeResult.getResponse();

            assertThat(probe.getStatus()).isEqualTo(real.getStatus());
            assertThat(comparable(probe)).isEqualTo(comparable(real));
            assertThat(probe.getContentAsString()).doesNotContain("tenant_not_found");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"ghostco.localhost", SUSPENDED_HOST})
    void spaRouteIsServedNotRejected(String probeHost) throws Exception {
        int real = chainMvc.perform(get("/login").header("Host", REAL_HOST)).andReturn().getResponse().getStatus();
        MockHttpServletResponse probe = chainMvc.perform(get("/login").header("Host", probeHost)).andReturn().getResponse();

        assertThat(probe.getStatus()).isEqualTo(real);
        assertThat(probe.getContentAsString()).doesNotContain("tenant_not_found");
    }

    private static RequestBuilder json(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder, String host, String body) {
        return builder.header("Host", host).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    /** Body minus the per-request fields (timestamp, traceId). */
    private JsonNode comparable(MockHttpServletResponse response) throws Exception {
        String body = response.getContentAsString();
        if (body.isBlank()) {
            return null;
        }
        JsonNode node = objectMapper.readTree(body);
        if (node instanceof tools.jackson.databind.node.ObjectNode object) {
            object.remove("timestamp");
            object.remove("traceId");
            if (object.get("fields") instanceof ArrayNode fields) {
                // Bean Validation reports violations in no fixed order.
                List<JsonNode> sorted = new ArrayList<>();
                fields.forEach(sorted::add);
                sorted.sort(Comparator.comparing(field -> field.path("field").asString()));
                fields.removeAll();
                sorted.forEach(fields::add);
            }
        }
        return node;
    }

    private void persistCompany(String subdomain, String schemaName, CompanyStatus status) {
        Company company = new Company();
        company.setName(subdomain + " Co");
        company.setSubdomain(subdomain);
        company.setSchemaName(schemaName);
        company.setStatus(status);
        entityManager.persist(company);
        entityManager.flush();
    }
}
