package org.twelve.aipp.authz;

import org.junit.jupiter.api.Test;
import org.twelve.aipp.host.AippProxyHeaders;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DataScopeContextTest {

    @Test
    void roundTripsThroughJsonAndBase64UrlHeader() {
        DataScopeContext ctx = new DataScopeContext(
                DataScopeContext.SCHEMA,
                "org_acme",
                "enterprise",
                "de305d54-75b4-431b-adb2-eb6b9e546014",
                "note-one::note_search",
                DataScope.NODE,
                true,
                NodeResolutionMode.IDS,
                List.of("n_esg", "n_esg_sub1", "n_esg"),
                List.of("/n_root/n_esg/"),
                "n_rd_be",
                List.of("n_rd_be", "n_esg"),
                List.of("n_root", "n_rd", "n_rd_be", "n_esg"),
                List.of("r_member", "r_esg_lead"),
                18L,
                42L,
                Map.of("max_results", 50));

        assertThat(AippProxyHeaders.AUTHZ_CONTEXT).isEqualTo("X-Ones-Authz-Context");
        assertThat(ctx.readableNodeIds()).containsExactly("n_esg", "n_esg_sub1");

        String encoded = ctx.encodeHeader();
        DataScopeContext decoded = DataScopeContext.decodeHeader(encoded);
        assertThat(decoded).isEqualTo(ctx);
        assertThat(DataScopeContext.fromJson(ctx.toJson())).isEqualTo(ctx);
    }

    @Test
    void noneScopeStripsOwnAndReadableNodes() {
        DataScopeContext ctx = new DataScopeContext(
                DataScopeContext.SCHEMA,
                "org_acme",
                "enterprise",
                "u-1",
                "note-one::note_search",
                DataScope.NONE,
                true,
                NodeResolutionMode.IDS,
                List.of("n_1"),
                List.of("/n_root/n_1/"),
                "n_1",
                List.of("n_1"),
                List.of("n_root", "n_1"),
                List.of("r_1"),
                1L,
                1L,
                Map.of());

        assertThat(ctx.includeOwn()).isFalse();
        assertThat(ctx.readableNodeIds()).isEmpty();
        assertThat(ctx.readableNodePaths()).isEmpty();
    }

    @Test
    void rejectsInvalidSchemaTenantPathsOrMissingPrefix() {
        assertThatThrownBy(() -> new DataScopeContext(
                "wrong-schema", "org_acme", "enterprise", "u-1", "",
                DataScope.OWN, true, NodeResolutionMode.IDS,
                List.of(), List.of(), null, List.of(), List.of(), List.of(), 0, 0, Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("schema");

        assertThatThrownBy(() -> DataScopeContext.ownOnly("bad tenant!", "enterprise", "u-1", ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tenant_id");

        assertThatThrownBy(() -> new DataScopeContext(
                DataScopeContext.SCHEMA, "org_acme", "enterprise", "u-1", "",
                DataScope.NODE, true, NodeResolutionMode.PATH_PREFIX,
                List.of(), List.of(), null, List.of(), List.of(), List.of(), 0, 0, Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("readable_node_paths");

        assertThatThrownBy(() -> new DataScopeContext(
                DataScopeContext.SCHEMA, "org_acme", "enterprise", "u-1", "",
                DataScope.NODE, true, NodeResolutionMode.PATH_PREFIX,
                List.of(), List.of("n_root/n_rd"), null, List.of(), List.of(), List.of(), 0, 0, Map.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("materialized path");

        assertThatThrownBy(() -> DataScopeContext.decodeHeader("!!!not-base64!!!"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
