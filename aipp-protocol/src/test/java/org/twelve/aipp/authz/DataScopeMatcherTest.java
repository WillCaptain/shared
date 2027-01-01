package org.twelve.aipp.authz;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DataScopeMatcherTest {

    @Test
    void enforcesTenantIsolationAndAllScopesInIdsMode() {
        DataScopeContext dualDeptLead = new DataScopeContext(
                DataScopeContext.SCHEMA, "org_acme", "enterprise", "alice", "note-one::note_search",
                DataScope.NODE, true, NodeResolutionMode.IDS,
                List.of("n_esg", "n_esg_sub1"), List.of("/n_root/n_esg/"),
                "n_rd_be", List.of("n_rd_be", "n_esg"),
                List.of("n_root", "n_rd", "n_rd_be", "n_esg"),
                List.of("r_member", "r_esg_lead"), 10, 20, Map.of());

        // Same tenant, own record in RD -> allowed via includeOwn
        assertThat(DataScopeMatcher.matchesScope(dualDeptLead, "org_acme", "alice", "n_rd_be", "/n_root/n_rd/n_rd_be/"))
                .isTrue();
        // Same tenant, colleague's record in RD -> DENIED (dual-position isolation!)
        assertThat(DataScopeMatcher.matchesScope(dualDeptLead, "org_acme", "bob", "n_rd_be", "/n_root/n_rd/n_rd_be/"))
                .isFalse();
        // Same tenant, colleague's record in ESG subtree -> allowed
        assertThat(DataScopeMatcher.matchesScope(dualDeptLead, "org_acme", "carol", "n_esg_sub1", "/n_root/n_esg/n_esg_sub1/"))
                .isTrue();
        // Different tenant -> always DENIED even if owner matches
        assertThat(DataScopeMatcher.matchesScope(dualDeptLead, "org_other", "alice", "n_esg", "/n_root/n_esg/"))
                .isFalse();
    }

    @Test
    void enforcesPathPrefixModeForLargeOrganizations() {
        DataScopeContext largeOrgDirector = new DataScopeContext(
                DataScopeContext.SCHEMA, "org_big", "enterprise", "director", "note-one::note_search",
                DataScope.CUSTOM_NODES, true, NodeResolutionMode.PATH_PREFIX,
                List.of(), List.of("/n_root/n_east/", "/n_root/n_south/"),
                "n_hq", List.of("n_hq"), List.of("n_root", "n_hq"), List.of("r_dir"), 1, 2, Map.of());

        assertThat(DataScopeMatcher.matchesScope(largeOrgDirector, "org_big", "other", "n_sh", "/n_root/n_east/n_sh/"))
                .isTrue();
        assertThat(DataScopeMatcher.matchesScope(largeOrgDirector, "org_big", "other", "n_sz", "/n_root/n_south/n_gd/n_sz/"))
                .isTrue();
        // Boundary safety: /n_root/n_east_2/ must NOT match /n_root/n_east/
        assertThat(DataScopeMatcher.matchesScope(largeOrgDirector, "org_big", "other", "n_east_2", "/n_root/n_east_2/"))
                .isFalse();
    }

    @Test
    void exactNodeIdsStayExactEvenAlongsidePathPrefixSubtrees() {
        DataScopeContext mixed = new DataScopeContext(
                DataScopeContext.SCHEMA, "org_big", "enterprise", "director", "note-one::note_search",
                DataScope.CUSTOM_NODES, false, NodeResolutionMode.PATH_PREFIX,
                List.of("n_exact_parent"), List.of("/n_root/n_subtree/"),
                "n_hq", List.of("n_hq"), List.of("n_root", "n_hq"), List.of("r_dir"), 1, 2, Map.of());

        // Exact node matches itself
        assertThat(DataScopeMatcher.matchesScope(mixed, "org_big", "other", "n_exact_parent", "/n_root/n_exact_parent/"))
                .isTrue();
        // Child of exact node MUST NOT match (no accidental prefix expansion)
        assertThat(DataScopeMatcher.matchesScope(mixed, "org_big", "other", "n_exact_child", "/n_root/n_exact_parent/n_exact_child/"))
                .isFalse();
        // Descendant of explicit subtree prefix matches
        assertThat(DataScopeMatcher.matchesScope(mixed, "org_big", "other", "n_sub_child", "/n_root/n_subtree/n_sub_child/"))
                .isTrue();
    }

    @Test
    void matchesResourceAclWithoutOrgTreeCallbackAndBlocksNoneScope() {
        DataScopeContext ctx = new DataScopeContext(
                DataScopeContext.SCHEMA, "org_acme", "enterprise", "alice", "note-one::note_search",
                DataScope.OWN, true, NodeResolutionMode.IDS,
                List.of(), List.of(), "n_rd_be",
                List.of("n_rd_be"), List.of("n_root", "n_rd", "n_rd_be"),
                List.of("r_member"), 1, 1, Map.of());

        // Direct user share
        assertThat(DataScopeMatcher.matchesAclEntry(ctx, "org_acme", "user", "alice", false)).isTrue();
        assertThat(DataScopeMatcher.matchesAclEntry(ctx, "org_acme", "user", "bob", false)).isFalse();
        // Role share
        assertThat(DataScopeMatcher.matchesAclEntry(ctx, "org_acme", "role", "r_member", false)).isTrue();
        // Ancestor node share: only matches when includeChildren=true
        assertThat(DataScopeMatcher.matchesAclEntry(ctx, "org_acme", "node", "n_rd", false)).isFalse();
        assertThat(DataScopeMatcher.matchesAclEntry(ctx, "org_acme", "node", "n_rd", true)).isTrue();
        // Exact member node share matches when includeChildren=false
        assertThat(DataScopeMatcher.matchesAclEntry(ctx, "org_acme", "node", "n_rd_be", false)).isTrue();
        // Cross-tenant ACL rejected
        assertThat(DataScopeMatcher.matchesAclEntry(ctx, "org_other", "user", "alice", false)).isFalse();

        // NONE scope cannot be bypassed by ACL
        DataScopeContext noneCtx = new DataScopeContext(
                DataScopeContext.SCHEMA, "org_acme", "enterprise", "alice", "note-one::note_search",
                DataScope.NONE, false, NodeResolutionMode.IDS,
                List.of(), List.of(), "n_rd_be",
                List.of("n_rd_be"), List.of("n_root", "n_rd", "n_rd_be"),
                List.of("r_member"), 1, 1, Map.of());
        assertThat(DataScopeMatcher.matchesAclEntry(noneCtx, "org_acme", "user", "alice", false)).isFalse();
    }

    @Test
    void compactsRedundantMaterializedPaths() {
        List<String> compacted = DataScopeMatcher.compactPaths(List.of(
                "/r/rd/be/team1/",
                "/r/rd/",
                "/r/sales/",
                "/r/rd/fe/",
                "/r/sales/east/"));

        assertThat(compacted).containsExactly("/r/rd/", "/r/sales/");
    }

    @Test
    void enforcesDirectReportsUserGroupAclDomainConstraintsAndFieldMasking() {
        DataScopeContext mgr = new DataScopeContext(
                DataScopeContext.SCHEMA, "org_acme", "enterprise", "mgr", "world::hr_query",
                DataScope.DIRECT_REPORTS, true, NodeResolutionMode.IDS,
                List.of(), List.of(), "n_rd", List.of("n_rd"), List.of("n_root", "n_rd"),
                List.of("r_mgr"), 1L, 1L,
                Map.of(
                        "filters", Map.of(
                                "region", Map.of("in", List.of("CN", "SG")),
                                "sensitivity", Map.of("lte", "internal")),
                        "mask_fields", List.of("salary", "id_card")),
                "/n_root/n_rd/",
                List.of("ug_hiring"),
                List.of("emp_1"),
                "confirm_required");

        // Direct report matching domain constraints -> allowed
        assertThat(DataScopeMatcher.matchesScope(mgr, "org_acme", "emp_1", "n_rd", "/n_root/n_rd/",
                Map.of("region", "CN", "sensitivity", "internal"))).isTrue();
        // Direct report violating sensitivity ceiling -> denied
        assertThat(DataScopeMatcher.matchesScope(mgr, "org_acme", "emp_1", "n_rd", "/n_root/n_rd/",
                Map.of("region", "CN", "sensitivity", "confidential"))).isFalse();
        // Non-report in same department -> denied under DIRECT_REPORTS
        assertThat(DataScopeMatcher.matchesScope(mgr, "org_acme", "emp_other", "n_rd", "/n_root/n_rd/",
                Map.of("region", "CN", "sensitivity", "public"))).isFalse();
        // Virtual user_group ACL matches
        assertThat(DataScopeMatcher.matchesAclEntry(mgr, "org_acme", "user_group", "ug_hiring", false)).isTrue();
        assertThat(DataScopeMatcher.matchesAclEntry(mgr, "org_acme", "user_group", "ug_other", false)).isFalse();
        // Field masking redacts only declared fields
        Map<String, Object> masked = DataScopeMatcher.applyFieldMasking(mgr,
                Map.of("name", "Bob", "salary", 50000, "id_card", "110101"));
        assertThat(masked).containsEntry("name", "Bob")
                .containsEntry("salary", "***")
                .containsEntry("id_card", "***");
    }

    @Test
    void supportsDisjunctiveFiltersExcludeFiltersPrefixAndUnifiedMatchesResource() {
        // OR allow clauses: (sensitivity <= internal) OR (kb_key in [hr-payroll]) AND NOT (kb_key in [board-secret])
        DataScopeContext ctx = new DataScopeContext(
                DataScopeContext.SCHEMA, "org_acme", "enterprise", "u-1", "ontology-rag::ontology_rag_retrieve",
                DataScope.ORG, true, NodeResolutionMode.IDS,
                List.of(), List.of(), "n_rd", List.of("n_rd"), List.of("n_root", "n_rd"),
                List.of("r_member"), 1L, 1L,
                Map.of(
                        "filters_any", List.of(
                                Map.of("sensitivity", Map.of("lte", "internal")),
                                Map.of("kb_key", Map.of("in", List.of("hr-payroll")))),
                        "exclude_filters", Map.of("kb_key", Map.of("in", List.of("board-secret")))),
                "/n_root/n_rd/", List.of(), List.of(), "inherit");

        assertThat(DataScopeMatcher.matchesDomainConstraints(ctx,
                Map.of("kb_key", "handbook", "sensitivity", "internal"))).isTrue();
        assertThat(DataScopeMatcher.matchesDomainConstraints(ctx,
                Map.of("kb_key", "hr-payroll", "sensitivity", "restricted"))).isTrue();
        assertThat(DataScopeMatcher.matchesExplicitResourceGrant(ctx, "kb_key",
                Map.of("kb_key", "hr-payroll", "sensitivity", "restricted"))).isTrue();
        assertThat(DataScopeMatcher.matchesExplicitResourceGrant(ctx, "kb_key",
                Map.of("kb_key", "handbook", "sensitivity", "internal"))).isFalse();
        assertThat(DataScopeMatcher.matchesDomainConstraints(ctx,
                Map.of("kb_key", "exec-only", "sensitivity", "restricted"))).isFalse();
        // Exclude filter overrides allow clause
        assertThat(DataScopeMatcher.matchesDomainConstraints(ctx,
                Map.of("kb_key", "board-secret", "sensitivity", "internal"))).isFalse();

        // Prefix & not_prefix operators
        DataScopeContext pathCtx = new DataScopeContext(
                DataScopeContext.SCHEMA, "org_acme", "enterprise", "u-1", "shared-knowledge-one::search",
                DataScope.ORG, true, NodeResolutionMode.IDS,
                List.of(), List.of(), null, List.of(), List.of(), List.of(), 1L, 1L,
                Map.of("filters", Map.of(
                        "folder_path", Map.of("prefix", List.of("/finance/reports", "legal")),
                        "doc_path", Map.of("not_prefix", "/finance/reports/drafts"))),
                null, List.of(), List.of(), "inherit");
        assertThat(DataScopeMatcher.matchesDomainConstraints(pathCtx,
                Map.of("folder_path", "finance/reports/q1.pdf", "doc_path", "finance/reports/q1.pdf"))).isTrue();
        assertThat(DataScopeMatcher.matchesDomainConstraints(pathCtx,
                Map.of("folder_path", "/finance/reports/drafts/x.pdf", "doc_path", "/finance/reports/drafts/x.pdf"))).isFalse();
        assertThat(DataScopeMatcher.matchesDomainConstraints(pathCtx,
                Map.of("folder_path", "/finance/reports_evil/x.pdf", "doc_path", "/finance/reports_evil/x.pdf"))).isFalse();

        // Canonical isOrgAdmin() via constraints + matchesResource respects exclude_filters even for orgAdmin
        DataScopeContext adminCtx = new DataScopeContext(
                DataScopeContext.SCHEMA, "org_acme", "enterprise", "admin-1", "ontology-rag::ontology_rag_retrieve",
                DataScope.ORG, true, NodeResolutionMode.IDS,
                List.of(), List.of(), null, List.of(), List.of(), List.of("custom-super"), 1L, 1L,
                Map.of("admin_level", "org_admin",
                        "exclude_filters", Map.of("kb_key", List.of("locked-vault"))),
                null, List.of(), List.of(), "inherit");
        assertThat(adminCtx.isOrgAdmin()).isTrue();
        assertThat(DataScopeMatcher.matchesResource(adminCtx, "org_acme", "other", "n_other", "/r/n_other/",
                Map.of("kb_key", "normal-kb"), List.of())).isTrue();
        assertThat(DataScopeMatcher.matchesResource(adminCtx, "org_acme", "other", "n_other", "/r/n_other/",
                Map.of("kb_key", "locked-vault"), List.of())).isFalse();
    }
}
