package org.twelve.aipp.authz;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DataScopeSqlBuilderTest {

    @Test
    void buildsFourLayerSqlWithTenantStructuralDomainAndAclIncludingUserGroups() {
        DataScopeContext ctx = new DataScopeContext(
                DataScopeContext.SCHEMA,
                "org_acme",
                "enterprise",
                "alice",
                "shared-knowledge-one::search",
                DataScope.NODE,
                true,
                NodeResolutionMode.PATH_PREFIX,
                List.of("n_exact"),
                List.of("/n_root/n_rd/"),
                "n_rd_be",
                List.of("n_rd_be"),
                List.of("n_root", "n_rd", "n_rd_be"),
                List.of("r_member"),
                3L,
                7L,
                Map.of("filters", Map.of("kb_id", Map.of("in", List.of("kb_rd", "kb_pub")))),
                "/n_root/n_rd/n_rd_be/",
                List.of("ug_alpha"),
                List.of("bob_report"),
                "inherit");

        DataScopeSqlBuilder.SqlPredicate pred = DataScopeSqlBuilder.forContext(ctx)
                .tenantColumn("d.tenant_id")
                .ownerColumn("d.owner_user_id")
                .nodeIdColumn("d.owner_node_id")
                .nodePathColumn("d.owner_node_path")
                .domainColumn("kb_id", "d.kb_id")
                .withAclExists("doc_acls", "tenant_id", "doc_id", "d.id")
                .build();

        assertThat(pred.sql()).contains("d.tenant_id = ?");
        assertThat(pred.sql()).contains("d.owner_user_id IN (?,?)");
        assertThat(pred.sql()).contains("d.owner_node_id IN (?)");
        assertThat(pred.sql()).contains("d.owner_node_path LIKE ? ESCAPE '\\'");
        assertThat(pred.sql()).contains("d.kb_id IN (?,?)");
        assertThat(pred.sql()).contains("acl.subject_type = 'user_group' AND acl.subject_id IN (?)");
        assertThat(pred.params()).contains("org_acme", "alice", "bob_report", "n_exact",
                "/n\\_root/n\\_rd/%", "kb_rd", "kb_pub", "ug_alpha");
    }

    @Test
    void handlesDirectReportsAndNoneScopeFailClosed() {
        DataScopeContext mgr = new DataScopeContext(
                DataScopeContext.SCHEMA, "org_acme", "enterprise", "mgr", "world::hr_query",
                DataScope.DIRECT_REPORTS, true, NodeResolutionMode.IDS,
                List.of(), List.of(), null, List.of(), List.of(), List.of(),
                1L, 1L, Map.of(), null, List.of(), List.of("emp1", "emp2"), "inherit");

        var pred = DataScopeSqlBuilder.forContext(mgr)
                .tenantColumn("tenant_id")
                .ownerColumn("employee_user_id")
                .build();
        assertThat(pred.sql()).isEqualTo("tenant_id = ? AND (employee_user_id IN (?,?,?))");
        assertThat(pred.params()).containsExactly("org_acme", "mgr", "emp1", "emp2");

        DataScopeContext none = new DataScopeContext(
                DataScopeContext.SCHEMA, "org_acme", "enterprise", "mgr", "world::hr_query",
                DataScope.NONE, true, NodeResolutionMode.IDS,
                List.of("n1"), List.of(), null, List.of(), List.of(), List.of(),
                1L, 1L, Map.of(), null, List.of(), List.of("emp1"), "inherit");
        var nonePred = DataScopeSqlBuilder.forContext(none).tenantColumn("tenant_id").build();
        assertThat(nonePred.sql()).isEqualTo("1 = 0");
        assertThat(nonePred.params()).isEmpty();
    }

    @Test
    void rejectsUnsafeSqlIdentifiers() {
        DataScopeContext ctx = DataScopeContext.ownOnly("org_acme", "enterprise", "u1", "app::fn");
        assertThatThrownBy(() -> DataScopeSqlBuilder.forContext(ctx).tenantColumn("tenant_id; DROP TABLE users"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
