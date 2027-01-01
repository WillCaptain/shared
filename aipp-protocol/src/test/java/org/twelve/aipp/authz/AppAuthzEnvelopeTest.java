package org.twelve.aipp.authz;

import org.junit.jupiter.api.Test;
import org.twelve.aipp.AippFunctionAuthoritySpec;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AppAuthzEnvelopeTest {

    @RequireFunctionAuthority(
            id = "note_delete",
            group = "note.write",
            risk = "destructive",
            requiresAuthority = true,
            defaultDataScope = DataScope.OWN)
    static class SampleAnnotatedEndpoint {}

    @Test
    void roundTripsEnvelopeAndKeepsPerFunctionReadableNodesStrictlyIsolated() {
        AppAuthzEnvelope env = new AppAuthzEnvelope(
                AppAuthzEnvelope.SCHEMA,
                "org_acme",
                "enterprise",
                "u-1",
                "note-one",
                true,
                "",
                "open",
                List.of("note-one::fn_a", "note-one::fn_b"),
                List.of("note-one::note_delete"),
                Map.of(
                        "note-one::fn_a", new AppAuthzEnvelope.FunctionScopeRule(
                                DataScope.CUSTOM_NODES, false, NodeResolutionMode.IDS,
                                List.of("node_a"), List.of()),
                        "note-one::fn_b", new AppAuthzEnvelope.FunctionScopeRule(
                                DataScope.CUSTOM_NODES, true, NodeResolutionMode.IDS,
                                List.of("node_b"), List.of())),
                "n_rd",
                List.of("n_rd"),
                List.of("n_root", "n_rd"),
                List.of("r_eng"),
                5L,
                9L);

        AppAuthzEnvelope decoded = AppAuthzEnvelope.decodeHeader(env.encodeHeader());
        assertThat(decoded.tenantId()).isEqualTo("org_acme");
        assertThat(decoded.evaluate("fn_a", true).allowed()).isTrue();
        assertThat(decoded.evaluate("note_delete", false).allowed()).isFalse();
        assertThat(decoded.evaluate("note_delete", false).reason()).isEqualTo(AippFunctionAuthoritySpec.DENY_EXPLICIT_DENY);
        assertThat(decoded.evaluate("note_list", false).allowed()).isTrue();
        assertThat(decoded.evaluate("note_admin_wipe", true).allowed()).isFalse();
        assertThat(decoded.evaluate("note_admin_wipe", true).reason()).isEqualTo(AippFunctionAuthoritySpec.DENY_GRANT_REQUIRED);

        // Per-function node isolation (P0-4): fn_a MUST NOT inherit node_b from fn_b
        DataScopeContext scopeA = decoded.resolveDataScope("fn_a", DataScope.OWN);
        assertThat(scopeA.scope()).isEqualTo(DataScope.CUSTOM_NODES);
        assertThat(scopeA.includeOwn()).isFalse();
        assertThat(scopeA.readableNodeIds()).containsExactly("node_a");
        assertThat(DataScopeMatcher.matchesScope(scopeA, "org_acme", "other", "node_a", "/r/node_a/")).isTrue();
        assertThat(DataScopeMatcher.matchesScope(scopeA, "org_acme", "other", "node_b", "/r/node_b/")).isFalse();

        DataScopeContext scopeB = decoded.resolveDataScope("fn_b", DataScope.OWN);
        assertThat(scopeB.readableNodeIds()).containsExactly("node_b");
        assertThat(DataScopeMatcher.matchesScope(scopeB, "org_acme", "other", "node_a", "/r/node_a/")).isFalse();
        assertThat(DataScopeMatcher.matchesScope(scopeB, "org_acme", "other", "node_b", "/r/node_b/")).isTrue();

        // Unlisted function with NODE fallback in enterprise org narrows safely to OWN (no node leak)
        DataScopeContext unlisted = decoded.resolveDataScope("note_list", DataScope.NODE);
        assertThat(unlisted.scope()).isEqualTo(DataScope.OWN);
        assertThat(unlisted.readableNodeIds()).isEmpty();
    }

    @Test
    void buildsFunctionPointDescriptorFromAnnotation() {
        RequireFunctionAuthority ann = SampleAnnotatedEndpoint.class.getAnnotation(RequireFunctionAuthority.class);
        FunctionPointDescriptor desc = FunctionPointDescriptor.fromAnnotation("note-one", ann);
        assertThat(desc.functionId()).isEqualTo("note-one::note_delete");
        assertThat(desc.groupKey()).isEqualTo("note.write");
        assertThat(desc.riskLevel()).isEqualTo("destructive");
        assertThat(desc.requiresAuthority()).isTrue();
        assertThat(desc.toWireMap()).containsEntry(AippFunctionAuthoritySpec.FIELD_FUNCTION_ID, "note-one::note_delete");
    }

    @Test
    void deduplicatesSharedNodeSetsFor14FunctionsWith60UuidsWithinHeaderBudget() {
        List<String> shared60 = new java.util.ArrayList<>();
        for (int i = 0; i < 60; i++) {
            shared60.add(java.util.UUID.randomUUID().toString());
        }
        String isolatedExtra = java.util.UUID.randomUUID().toString();

        List<String> allowed = new java.util.ArrayList<>();
        Map<String, AppAuthzEnvelope.FunctionScopeRule> rules = new java.util.LinkedHashMap<>();
        for (int i = 0; i < 14; i++) {
            String fid = "memory-one::fn_" + i;
            allowed.add(fid);
            rules.put(fid, new AppAuthzEnvelope.FunctionScopeRule(
                    DataScope.CUSTOM_NODES, true, NodeResolutionMode.IDS, shared60, List.of()));
        }
        // Add a 15th function with a distinct node to prove deduplication never merges distinct sets
        allowed.add("memory-one::fn_isolated");
        rules.put("memory-one::fn_isolated", new AppAuthzEnvelope.FunctionScopeRule(
                DataScope.CUSTOM_NODES, false, NodeResolutionMode.IDS, List.of(isolatedExtra), List.of()));

        AppAuthzEnvelope env = new AppAuthzEnvelope(
                AppAuthzEnvelope.SCHEMA, "org_acme", "enterprise", "u-1", "memory-one",
                true, "", "allowlist", allowed, List.of(), rules,
                shared60.get(0), List.of(shared60.get(0)), List.of("root", shared60.get(0)),
                List.of("r_member"), 1L, 1L);

        assertThat(env.nodeSets()).hasSize(2);
        String encoded = env.encodeHeader();
        assertThat(encoded.length()).isLessThan(8_000);

        AppAuthzEnvelope decoded = AppAuthzEnvelope.decodeHeader(encoded);
        DataScopeContext fn0 = decoded.resolveDataScope("memory-one::fn_0", DataScope.OWN);
        assertThat(fn0.readableNodeIds()).containsExactlyElementsOf(shared60);
        assertThat(fn0.readableNodeIds()).doesNotContain(isolatedExtra);

        DataScopeContext iso = decoded.resolveDataScope("memory-one::fn_isolated", DataScope.OWN);
        assertThat(iso.readableNodeIds()).containsExactly(isolatedExtra);
        assertThat(iso.readableNodeIds()).doesNotContain(shared60.get(0));
    }

    @Test
    void enforcesAppIdMatchPrimaryNodePathValidationAndNonInheritableThreadLocal() throws Exception {
        // P0-2: cross-app envelope replay must fail closed even when default_tool_policy=open
        AppAuthzEnvelope appA = new AppAuthzEnvelope(
                AppAuthzEnvelope.SCHEMA, "org_acme", "enterprise", "u-1", "app-a",
                true, "", "open", List.of(), List.of(), Map.of(), Map.of(),
                "n_be", List.of("n_be"), List.of("n_root", "n_be"), List.of("r_eng"),
                1L, 2L, "/n_root/n_rd/n_be/");
        assertThat(appA.evaluate("app-b::read_secret", false).allowed()).isFalse();
        assertThat(appA.evaluate("app-b::read_secret", false).reason()).isEqualTo(AppAuthzEnvelope.DENY_APP_MISMATCH);
        assertThat(appA.evaluateForApp("app-b", "read_secret", false).allowed()).isFalse();

        // P0-4: primary_node_path survives encode/decode & resolveDataScope even for OWN write tools
        AppAuthzEnvelope decoded = AppAuthzEnvelope.decodeHeader(appA.encodeHeader());
        assertThat(decoded.primaryNodePath()).isEqualTo("/n_root/n_rd/n_be/");
        DataScopeContext ownScope = decoded.resolveDataScope("app-a::write_doc", DataScope.OWN);
        assertThat(ownScope.primaryNodePath()).isEqualTo("/n_root/n_rd/n_be/");
        assertThat(ownScope.readableNodePaths()).isEmpty();

        // P1-1: AuthzContextHolder must NOT leak into child threads
        var leaked = new java.util.concurrent.atomic.AtomicReference<String>();
        try (var ignored = AuthzContextHolder.bind("u-1", "org_acme", ownScope, decoded)) {
            assertThat(AuthzContextHolder.currentOwnerNodePath()).isEqualTo("/n_root/n_rd/n_be/");
            Thread child = new Thread(() -> leaked.set(AuthzContextHolder.currentTenantId()));
            child.start();
            child.join();
        }
        assertThat(leaked.get()).isNull();

        // P2-1: malformed fields fail with IllegalArgumentException (never 500)
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new AppAuthzEnvelope(
                AppAuthzEnvelope.SCHEMA, "bad tenant!", "enterprise", "u-1", "app-a",
                true, "", "open", List.of(), List.of(), Map.of(), "n1", List.of(), List.of(), List.of(), 1L, 1L))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new AppAuthzEnvelope(
                AppAuthzEnvelope.SCHEMA, "org_acme", "invalid_type", "u-1", "app-a",
                true, "", "open", List.of(), List.of(), Map.of(), "n1", List.of(), List.of(), List.of(), 1L, 1L))
                .isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new AppAuthzEnvelope(
                AppAuthzEnvelope.SCHEMA, "org_acme", "enterprise", "u-1", "app-a",
                true, "", "open", List.of(), List.of(),
                Map.of("app-a::fn", new AppAuthzEnvelope.FunctionScopeRule(
                        DataScope.NODE, true, NodeResolutionMode.IDS, List.of(), List.of(), "missing_ref")),
                Map.of(), "n1", List.of(), List.of(), List.of(), 1L, 1L, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unknown node_set_ref");
    }

    @Test
    void propagatesCanonicalAdminLevelThroughEnvelopeAndResolvedDataScope() {
        AppAuthzEnvelope adminEnv = new AppAuthzEnvelope(
                AppAuthzEnvelope.SCHEMA, "org_acme", "enterprise", "u-admin", "ontology-rag",
                true, "", "open", List.of("ontology-rag::*"), List.of(), Map.of(), null,
                "n_root", List.of("n_root"), List.of("n_root"), List.of("custom-sec-role"),
                1L, 1L, "/n_root/", List.of(), false, "org_admin");
        AppAuthzEnvelope decoded = AppAuthzEnvelope.decodeHeader(adminEnv.encodeHeader());
        assertThat(decoded.isOrgAdmin()).isTrue();
        DataScopeContext ds = decoded.resolveDataScope("ontology-rag::ontology_rag_retrieve", DataScope.ORG);
        assertThat(ds.isOrgAdmin()).isTrue();
        assertThat(ds.adminLevel()).isEqualTo("org_admin");

        AppAuthzEnvelope memberEnv = new AppAuthzEnvelope(
                AppAuthzEnvelope.SCHEMA, "org_acme", "enterprise", "u-member", "ontology-rag",
                true, "", "allowlist", List.of("ontology-rag::ontology_rag_retrieve"), List.of(), Map.of(), null,
                "n_rd", List.of("n_rd"), List.of("n_root", "n_rd"), List.of("member"),
                1L, 1L, "/n_root/n_rd/", List.of(), false, "none");
        assertThat(AppAuthzEnvelope.decodeHeader(memberEnv.encodeHeader()).isOrgAdmin()).isFalse();
        assertThat(memberEnv.resolveDataScope("ontology-rag::ontology_rag_retrieve", DataScope.OWN).isOrgAdmin()).isFalse();
    }

    @Test
    void wildcardFunctionScopeRuleAppliesOnlyToAllowedFunctionsWithoutOverride() {
        AppAuthzEnvelope.FunctionScopeRule wildcardRule = new AppAuthzEnvelope.FunctionScopeRule(
                DataScope.ORG, true, NodeResolutionMode.IDS, List.of(), List.of(), null, List.of(),
                Map.of("filters", Map.of("sensitivity", Map.of("lte", "internal"))), null);
        AppAuthzEnvelope.FunctionScopeRule writeRule = new AppAuthzEnvelope.FunctionScopeRule(
                DataScope.OWN, true, NodeResolutionMode.IDS, List.of(), List.of(), null, List.of(),
                Map.of("filters", Map.of("kb_key", List.of("exec-kb"))), null);

        AppAuthzEnvelope env = new AppAuthzEnvelope(
                AppAuthzEnvelope.SCHEMA, "org-1", "enterprise", "u-1", "ontology-rag",
                true, "", "allowlist",
                List.of("ontology-rag::ontology_rag_retrieve", "ontology-rag::ontology_rag_kb_update"),
                List.of(),
                Map.of("ontology-rag::*", wildcardRule, "ontology-rag::ontology_rag_kb_update", writeRule),
                null, "n-1", List.of("n-1"), List.of("n-1"), List.of("member"),
                1L, 1L, "/root/n-1/", List.of(), false, "none");

        DataScopeContext readScope = env.resolveDataScope("ontology-rag::ontology_rag_retrieve", DataScope.OWN);
        assertThat(readScope.scope()).isEqualTo(DataScope.ORG);
        assertThat(readScope.constraints()).containsKey("filters");

        DataScopeContext writeScope = env.resolveDataScope("ontology-rag::ontology_rag_kb_update", DataScope.OWN);
        assertThat(writeScope.scope()).isEqualTo(DataScope.OWN);
        assertThat(writeScope.constraints().toString()).contains("exec-kb");

        // Denied/unlisted function must NEVER inherit the wildcard app::* rule
        DataScopeContext deniedScope = env.resolveDataScope("ontology-rag::ontology_rag_kb_delete", DataScope.OWN);
        assertThat(deniedScope.scope()).isEqualTo(DataScope.OWN);
        assertThat(deniedScope.domainFilterClauses()).isEmpty();
    }

    @Test
    void compressesLargeConstraintHeavyEnvelopesWithGzipAndRoundTrips() {
        List<String> allowed = new java.util.ArrayList<>();
        Map<String, AppAuthzEnvelope.FunctionScopeRule> rules = new java.util.LinkedHashMap<>();
        List<String> manyKeys = java.util.stream.IntStream.range(0, 20)
                .mapToObj(i -> "enterprise-knowledge-base-resource-key-" + i)
                .toList();
        for (int i = 0; i < 30; i++) {
            String fid = "ontology-rag::tool_" + i;
            allowed.add(fid);
            rules.put(fid, new AppAuthzEnvelope.FunctionScopeRule(
                    DataScope.ORG, true, NodeResolutionMode.IDS, List.of(), List.of(), null, List.of(),
                    Map.of(
                            "filters", Map.of("kb_key", manyKeys),
                            "exclude_filters", Map.of("kb_key", List.of("blocked-kb-" + i))),
                    null));
        }

        AppAuthzEnvelope env = new AppAuthzEnvelope(
                AppAuthzEnvelope.SCHEMA, "org-big", "enterprise", "u-1", "ontology-rag",
                true, "", "allowlist", allowed, List.of(), rules, null,
                "n-root", List.of("n-root"), List.of("n-root"), List.of("member"),
                1L, 2L, "/n-root/", List.of(), false, "none");

        String encoded = env.encodeHeader();
        assertThat(encoded).startsWith(AppAuthzEnvelope.GZIP_PREFIX);
        assertThat(encoded.length()).isLessThan(4_000);

        AppAuthzEnvelope decoded = AppAuthzEnvelope.decodeHeader(encoded);
        assertThat(decoded.allowedFunctionIds()).hasSize(30);
        DataScopeContext ds = decoded.resolveDataScope("ontology-rag::tool_5", DataScope.OWN);
        assertThat(ds.scope()).isEqualTo(DataScope.ORG);
        assertThat(DataScopeMatcher.matchesDomainConstraints(ds, Map.of("kb_key", "enterprise-knowledge-base-resource-key-3"))).isTrue();
        assertThat(DataScopeMatcher.matchesDomainConstraints(ds, Map.of("kb_key", "blocked-kb-5"))).isFalse();
    }
}
