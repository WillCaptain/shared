package org.twelve.aipp.authz.spring;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.twelve.aipp.AippFunctionAuthoritySpec;
import org.twelve.aipp.authz.AppAuthzEnvelope;
import org.twelve.aipp.authz.AuthzContextHolder;
import org.twelve.aipp.authz.DataScope;
import org.twelve.aipp.authz.DataScopeContext;
import org.twelve.aipp.authz.NodeResolutionMode;
import org.twelve.aipp.authz.RequireFunctionAuthority;
import org.twelve.aipp.host.AippProxyHeaders;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
                    "function_id", scope == null ? "" : scope.functionId(),
                    "scope", scope == null ? "" : scope.scope().wire(),
                    "nodes", scope == null ? List.of() : scope.readableNodeIds());
        }

        @DeleteMapping("/api/demo/wipe")
        @RequireFunctionAuthority(id = "demo_wipe", group = "demo.admin", risk = "destructive", requiresAuthority = true)
        public Map<String, Object> wipe() {
            return Map.of("ok", true);
        }

        @PostMapping("/api/tools/{name}")
        public Map<String, Object> unannotatedTool(@PathVariable("name") String name) {
            var scope = AuthzContextHolder.currentDataScope();
            return Map.of(
                    "ok", true,
                    "tool", name,
                    "channel", AuthzContextHolder.currentCallerChannel() == null ? "" : AuthzContextHolder.currentCallerChannel(),
                    "scope", scope == null ? "" : scope.scope().wire(),
                    "function_id", scope == null ? "" : scope.functionId());
        }
    }

    @Test
    void filterAndInterceptorEnforceEnvelopeAndOverrideGenericDataScopePerFunction() throws Exception {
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
                Map.of("demo-one::demo_search", new AppAuthzEnvelope.FunctionScopeRule(
                        DataScope.NODE, true, NodeResolutionMode.IDS, List.of("n_rd"), List.of())),
                "n_rd",
                List.of("n_rd"),
                List.of("n_root", "n_rd"),
                List.of("r_eng"),
                2L,
                4L);
        String encoded = env.encodeHeader();
        // Generic proxy header with empty functionId and OWN scope must be replaced with demo_search's NODE rule
        String genericScopeHeader = DataScopeContext.ownOnly("org_acme", "enterprise", "u-1", "").encodeHeader();

        mvc.perform(get("/api/demo/search")
                        .header(AippProxyHeaders.USER_ID, "u-1")
                        .header(AippProxyHeaders.ORG_ID, "org_acme")
                        .header(AippProxyHeaders.AUTHZ_CONTEXT, genericScopeHeader)
                        .header(AippProxyHeaders.APP_AUTHZ, encoded))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenant").value("org_acme"))
                .andExpect(jsonPath("$.function_id").value("demo-one::demo_search"))
                .andExpect(jsonPath("$.scope").value("node"))
                .andExpect(jsonPath("$.nodes[0]").value("n_rd"));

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
                .andExpect(jsonPath("$.reason").value(AippFunctionAuthoritySpec.DENY_AUTHORITY_UNAVAILABLE));

        // Even with requireEnvelope=false, a multi-tenant Host request (X-Ones-Org-Id present) without envelope fails closed
        MockMvc softMvc = MockMvcBuilders.standaloneSetup(new DemoController())
                .addFilters(new AippAuthzContextFilter())
                .addInterceptors(new AippFunctionAuthorityInterceptor("demo-one", false))
                .build();
        softMvc.perform(get("/api/demo/search")
                        .header(AippProxyHeaders.USER_ID, "u-1")
                        .header(AippProxyHeaders.ORG_ID, "org_acme"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value(AippFunctionAuthoritySpec.DENY_AUTHORITY_UNAVAILABLE));

        // Mismatched tenant header fails closed in filter
        MockHttpServletRequest badReq = new MockHttpServletRequest("GET", "/api/demo/search");
        badReq.addHeader(AippProxyHeaders.USER_ID, "u-1");
        badReq.addHeader(AippProxyHeaders.ORG_ID, "org_other");
        badReq.addHeader(AippProxyHeaders.APP_AUTHZ, encoded);
        MockHttpServletResponse badRes = new MockHttpServletResponse();
        new AippAuthzContextFilter().doFilter(badReq, badRes, (r, s) -> {});
        assertThat(badRes.getStatus()).isEqualTo(403);

        // P0-2: envelope issued for another app (even with default_tool_policy=open) MUST be rejected with 403
        AppAuthzEnvelope otherAppEnv = new AppAuthzEnvelope(
                AppAuthzEnvelope.SCHEMA, "org_acme", "enterprise", "u-1", "other-app",
                true, "", "open", List.of(), List.of(), Map.of(),
                "n_rd", List.of("n_rd"), List.of("n_root", "n_rd"), List.of("r_eng"), 1L, 1L);
        mvc.perform(get("/api/demo/search")
                        .header(AippProxyHeaders.USER_ID, "u-1")
                        .header(AippProxyHeaders.ORG_ID, "org_acme")
                        .header(AippProxyHeaders.APP_AUTHZ, otherAppEnv.encodeHeader()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value(AppAuthzEnvelope.DENY_APP_MISMATCH));
    }

    @Test
    void unannotatedToolEndpointAutomaticallyEnforcesEnvelopeAndAgentMode() throws Exception {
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
                List.of("demo-one::human_tool"),
                List.of("demo-one::blocked_tool"),
                Map.of("demo-one::human_tool", new AppAuthzEnvelope.FunctionScopeRule(
                        DataScope.DIRECT_REPORTS, true, NodeResolutionMode.IDS,
                        List.of(), List.of(), "", List.of("u-rep-1"), Map.of(),
                        AippFunctionAuthoritySpec.AGENT_MODE_HUMAN_ONLY)),
                Map.of(),
                "n_rd",
                List.of("n_rd"),
                List.of("n_root", "n_rd"),
                List.of("r_eng"),
                1L,
                2L,
                "",
                List.of("ug-1"));

        // Standalone non-envelope call stays unaffected for legacy unit tests
        mvc.perform(post("/api/tools/human_tool"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tool").value("human_tool"));

        // Explicitly denied unannotated tool is blocked when envelope is present
        mvc.perform(post("/api/tools/blocked_tool")
                        .header(AippProxyHeaders.USER_ID, "u-1")
                        .header(AippProxyHeaders.ORG_ID, "org_acme")
                        .header(AippProxyHeaders.APP_AUTHZ, env.encodeHeader()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value(AippFunctionAuthoritySpec.DENY_EXPLICIT_DENY));

        // human_only blocks interactive_agent calls
        mvc.perform(post("/api/tools/human_tool")
                        .header(AippProxyHeaders.USER_ID, "u-1")
                        .header(AippProxyHeaders.ORG_ID, "org_acme")
                        .header(AippProxyHeaders.CALLER_CHANNEL, AippFunctionAuthoritySpec.CHANNEL_INTERACTIVE_AGENT)
                        .header(AippProxyHeaders.APP_AUTHZ, env.encodeHeader()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value(AippFunctionAuthoritySpec.DENY_HUMAN_ONLY));

        // human_ui succeeds and binds DIRECT_REPORTS DataScopeContext automatically
        mvc.perform(post("/api/tools/human_tool")
                        .header(AippProxyHeaders.USER_ID, "u-1")
                        .header(AippProxyHeaders.ORG_ID, "org_acme")
                        .header(AippProxyHeaders.CALLER_CHANNEL, AippFunctionAuthoritySpec.CHANNEL_HUMAN_UI)
                        .header(AippProxyHeaders.APP_AUTHZ, env.encodeHeader()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.channel").value(AippFunctionAuthoritySpec.CHANNEL_HUMAN_UI))
                .andExpect(jsonPath("$.scope").value("direct_reports"))
                .andExpect(jsonPath("$.function_id").value("demo-one::human_tool"));
    }
}
