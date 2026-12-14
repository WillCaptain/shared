package org.twelve.aipp.authz.spring;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.twelve.aipp.AippFunctionAuthoritySpec;
import org.twelve.aipp.authz.AppAuthzEnvelope;
import org.twelve.aipp.authz.AuthzContextHolder;
import org.twelve.aipp.authz.DataScope;
import org.twelve.aipp.authz.NodeResolutionMode;
import org.twelve.aipp.authz.RequireFunctionAuthority;
import org.twelve.aipp.host.AippProxyHeaders;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AippFunctionAuthorityInterceptorTest {

    @RestController
    static class DemoController {
        @GetMapping("/api/demo/search")
        @RequireFunctionAuthority(id = "demo_search", group = "demo.read", defaultDataScope = DataScope.NODE)
        public Map<String, Object> search() {
            var scope = AuthzContextHolder.currentDataScope();
            return Map.of(
                    "ok", true,
                    "tenant", AuthzContextHolder.currentTenantId(),
                    "scope", scope == null ? "" : scope.scope().wire());
        }

        @DeleteMapping("/api/demo/wipe")
        @RequireFunctionAuthority(id = "demo_wipe", group = "demo.admin", risk = "destructive", requiresAuthority = true)
        public Map<String, Object> wipe() {
            return Map.of("ok", true);
        }
    }

    @Test
    void filterAndInterceptorEnforceEnvelopeAndBindResolvedDataScope() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new DemoController())
                .addFilters(new AippAuthzContextFilter())
                .addInterceptors(new AippFunctionAuthorityInterceptor("demo-one", true))
                .build();

        AppAuthzEnvelope env = new AppAuthzEnvelope(
                AppAuthzEnvelope.SCHEMA,
                "org_acme",
                "enterprise",
                "u-1",
                "demo-one",
                true,
                "",
                "open",
                List.of("demo-one::demo_search"),
                List.of("demo-one::demo_wipe"),
                Map.of("demo-one::demo_search", DataScope.NODE),
                "n_rd",
                List.of("n_rd"),
                List.of("n_root", "n_rd"),
                List.of("r_eng"),
                List.of("n_rd"),
                List.of("/n_root/n_rd/"),
                NodeResolutionMode.IDS,
                2L,
                4L);
        String encoded = env.encodeHeader();

        // Allowed endpoint receives bound tenant and resolved NODE DataScopeContext
        mvc.perform(get("/api/demo/search")
                        .header(AippProxyHeaders.USER_ID, "u-1")
                        .header(AippProxyHeaders.ORG_ID, "org_acme")
                        .header(AippProxyHeaders.APP_AUTHZ, encoded))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenant").value("org_acme"))
                .andExpect(jsonPath("$.scope").value("node"));

        // Explicitly denied endpoint is blocked with 403 JSON before controller runs
        mvc.perform(delete("/api/demo/wipe")
                        .header(AippProxyHeaders.USER_ID, "u-1")
                        .header(AippProxyHeaders.ORG_ID, "org_acme")
                        .header(AippProxyHeaders.APP_AUTHZ, encoded))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("function_authority_denied"))
                .andExpect(jsonPath("$.function_id").value("demo-one::demo_wipe"))
                .andExpect(jsonPath("$.reason").value(AippFunctionAuthoritySpec.DENY_EXPLICIT_DENY));

        // Missing envelope under requireEnvelope=true fails closed
        mvc.perform(get("/api/demo/search"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value(AippFunctionAuthoritySpec.DENY_GRANT_REQUIRED));

        // Mismatched tenant header fails closed in filter
        MockHttpServletRequest badReq = new MockHttpServletRequest("GET", "/api/demo/search");
        badReq.addHeader(AippProxyHeaders.USER_ID, "u-1");
        badReq.addHeader(AippProxyHeaders.ORG_ID, "org_other");
        badReq.addHeader(AippProxyHeaders.APP_AUTHZ, encoded);
        MockHttpServletResponse badRes = new MockHttpServletResponse();
        new AippAuthzContextFilter().doFilter(badReq, badRes, (r, s) -> {});
        assertThat(badRes.getStatus()).isEqualTo(403);
    }
}
