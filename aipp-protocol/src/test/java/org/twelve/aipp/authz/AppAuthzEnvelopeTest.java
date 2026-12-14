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
}
