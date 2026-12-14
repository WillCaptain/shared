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
    void roundTripsEnvelopeAndEvaluatesPrecedenceDeterministically() {
        AppAuthzEnvelope env = new AppAuthzEnvelope(
                AppAuthzEnvelope.SCHEMA,
                "org_acme",
                "enterprise",
                "u-1",
                "note-one",
                true,
                "",
                "open",
                List.of("note-one::note_search"),
                List.of("note-one::note_delete"),
                Map.of("note-one::note_search", DataScope.NODE),
                "n_rd",
                List.of("n_rd"),
                List.of("n_root", "n_rd"),
                List.of("r_eng"),
                List.of("n_rd", "n_rd_be"),
                List.of("/n_root/n_rd/"),
                NodeResolutionMode.IDS,
                5L,
                9L);

        AppAuthzEnvelope decoded = AppAuthzEnvelope.decodeHeader(env.encodeHeader());
        assertThat(decoded.tenantId()).isEqualTo("org_acme");
        assertThat(decoded.evaluate("note_search", true).allowed()).isTrue();
        assertThat(decoded.evaluate("note_delete", false).allowed()).isFalse();
        assertThat(decoded.evaluate("note_delete", false).reason()).isEqualTo(AippFunctionAuthoritySpec.DENY_EXPLICIT_DENY);
        assertThat(decoded.evaluate("note_list", false).allowed()).isTrue();
        assertThat(decoded.evaluate("note_admin_wipe", true).allowed()).isFalse();
        assertThat(decoded.evaluate("note_admin_wipe", true).reason()).isEqualTo(AippFunctionAuthoritySpec.DENY_GRANT_REQUIRED);

        DataScopeContext scope = decoded.resolveDataScope("note_search", DataScope.OWN);
        assertThat(scope.scope()).isEqualTo(DataScope.NODE);
        assertThat(scope.readableNodeIds()).containsExactly("n_rd", "n_rd_be");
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
}
