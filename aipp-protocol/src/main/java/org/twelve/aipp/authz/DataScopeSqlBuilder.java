package org.twelve.aipp.authz;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure, parameterized SQL predicate builder translating a validated {@link DataScopeContext} into
 * a safe PostgreSQL / ANSI SQL {@code WHERE} clause covering all 4 authorization layers:
 * <ol>
 *   <li>Tenant Hard Wall ({@code tenant_id = ?})</li>
 *   <li>Structural Scope ({@code NONE / OWN / DIRECT_REPORTS / SELF_NODE / NODE / CUSTOM_NODES / ORG})</li>
 *   <li>Declarative Domain Filter Pushdown ({@code constraints.filters})</li>
 *   <li>Optional Resource-Level ACL {@code EXISTS} clause ({@code user / role / user_group / node})</li>
 * </ol>
 */
public final class DataScopeSqlBuilder {

    private static final Pattern SAFE_IDENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_.]*");

    public record SqlPredicate(String sql, List<Object> params) {
        public SqlPredicate {
            sql = sql == null || sql.isBlank() ? "1 = 0" : sql;
            params = params == null ? List.of() : List.copyOf(params);
        }
    }

    private final DataScopeContext ctx;
    private String tenantColumn;
    private String ownerColumn;
    private String nodeIdColumn;
    private String nodePathColumn;
    private final Map<String, String> domainColumns = new LinkedHashMap<>();

    private String aclTable;
    private String aclTenantColumn;
    private String aclResourceIdColumn;
    private String recordIdColumn;
    private String aclSubjectTypeColumn = "subject_type";
    private String aclSubjectIdColumn = "subject_id";
    private String aclIncludeChildrenColumn = "include_children";

    private DataScopeSqlBuilder(DataScopeContext ctx) {
        this.ctx = ctx;
    }

    public static DataScopeSqlBuilder forContext(DataScopeContext ctx) {
        return new DataScopeSqlBuilder(ctx);
    }

    public DataScopeSqlBuilder tenantColumn(String col) {
        this.tenantColumn = safeIdent(col, "tenantColumn");
        return this;
    }

    public DataScopeSqlBuilder ownerColumn(String col) {
        this.ownerColumn = safeIdent(col, "ownerColumn");
        return this;
    }

    public DataScopeSqlBuilder nodeIdColumn(String col) {
        this.nodeIdColumn = safeIdent(col, "nodeIdColumn");
        return this;
    }

    public DataScopeSqlBuilder nodePathColumn(String col) {
        this.nodePathColumn = safeIdent(col, "nodePathColumn");
        return this;
    }

    /** Maps a {@code constraints.filters} key to a SQL column for database-side pushdown. */
    public DataScopeSqlBuilder domainColumn(String constraintKey, String sqlColumn) {
        if (constraintKey != null && !constraintKey.isBlank()) {
            this.domainColumns.put(constraintKey.trim(), safeIdent(sqlColumn, "sqlColumn"));
        }
        return this;
    }

    /** Adds an optional same-tenant Resource ACL {@code EXISTS (...)} OR branch. */
    public DataScopeSqlBuilder withAclExists(
            String aclTable,
            String aclTenantColumn,
            String aclResourceIdColumn,
            String recordIdColumn) {
        this.aclTable = safeIdent(aclTable, "aclTable");
        this.aclTenantColumn = safeIdent(aclTenantColumn, "aclTenantColumn");
        this.aclResourceIdColumn = safeIdent(aclResourceIdColumn, "aclResourceIdColumn");
        this.recordIdColumn = safeIdent(recordIdColumn, "recordIdColumn");
        return this;
    }

    public DataScopeSqlBuilder aclSubjectColumns(
            String subjectTypeColumn, String subjectIdColumn, String includeChildrenColumn) {
        this.aclSubjectTypeColumn = safeIdent(subjectTypeColumn, "subjectTypeColumn");
        this.aclSubjectIdColumn = safeIdent(subjectIdColumn, "subjectIdColumn");
        this.aclIncludeChildrenColumn = safeIdent(includeChildrenColumn, "includeChildrenColumn");
        return this;
    }

    public SqlPredicate build() {
        if (ctx == null || ctx.scope() == DataScope.NONE) {
            return new SqlPredicate("1 = 0", List.of());
        }

        List<String> topClauses = new ArrayList<>();
        List<Object> params = new ArrayList<>();

        // Layer 1: Tenant Hard Wall
        if (tenantColumn != null) {
            topClauses.add(tenantColumn + " = ?");
            params.add(ctx.tenantId());
        }

        // Layer 2 + Layer 3: Structural scope combined with domain filter pushdown
        List<Object> scopeParams = new ArrayList<>();
        String structural = buildStructuralClause(scopeParams);

        List<Object> domainParams = new ArrayList<>();
        String domain = buildDomainClause(domainParams);

        String scopedAccess;
        List<Object> scopedParams = new ArrayList<>();
        if (domain != null) {
            scopedAccess = "(" + structural + " AND " + domain + ")";
            scopedParams.addAll(scopeParams);
            scopedParams.addAll(domainParams);
        } else {
            scopedAccess = structural;
            scopedParams.addAll(scopeParams);
        }

        // Layer 4: Resource ACL OR branch (still bounded by Layer 1 tenant hard wall)
        if (aclTable != null) {
            List<Object> aclParams = new ArrayList<>();
            String aclClause = buildAclClause(aclParams);
            if (aclClause != null) {
                topClauses.add("(" + scopedAccess + " OR " + aclClause + ")");
                params.addAll(scopedParams);
                params.addAll(aclParams);
            } else {
                topClauses.add(scopedAccess);
                params.addAll(scopedParams);
            }
        } else {
            topClauses.add(scopedAccess);
            params.addAll(scopedParams);
        }

        return new SqlPredicate(String.join(" AND ", topClauses), params);
    }

    private String buildStructuralClause(List<Object> params) {
        if (ctx.scope() == DataScope.ORG) {
            return "1 = 1";
        }
        List<String> orParts = new ArrayList<>();

        // Owner match (OWN + includeOwn + DIRECT_REPORTS)
        Set<String> allowedOwners = new LinkedHashSet<>();
        if (ctx.includeOwn()) {
            allowedOwners.add(ctx.userId());
        }
        if (ctx.scope() != DataScope.OWN && !ctx.readableUserIds().isEmpty()) {
            allowedOwners.addAll(ctx.readableUserIds());
        }
        if (!allowedOwners.isEmpty() && ownerColumn != null) {
            if (allowedOwners.size() == 1) {
                orParts.add(ownerColumn + " = ?");
                params.add(allowedOwners.iterator().next());
            } else {
                orParts.add(ownerColumn + " IN (" + placeholders(allowedOwners.size()) + ")");
                params.addAll(allowedOwners);
            }
        }

        if (ctx.scope() == DataScope.SELF_NODE
                || ctx.scope() == DataScope.NODE
                || ctx.scope() == DataScope.CUSTOM_NODES) {
            if (nodeIdColumn != null && !ctx.readableNodeIds().isEmpty()) {
                orParts.add(nodeIdColumn + " IN (" + placeholders(ctx.readableNodeIds().size()) + ")");
                params.addAll(ctx.readableNodeIds());
            }
            if (ctx.resolutionMode() == NodeResolutionMode.PATH_PREFIX
                    && nodePathColumn != null
                    && !ctx.readableNodePaths().isEmpty()) {
                for (String prefix : ctx.readableNodePaths()) {
                    orParts.add(nodePathColumn + " LIKE ? ESCAPE '\\'");
                    params.add(escapeLike(prefix) + "%");
                }
            }
        }

        if (orParts.isEmpty()) {
            return "1 = 0";
        }
        return "(" + String.join(" OR ", orParts) + ")";
    }

    private String buildDomainClause(List<Object> params) {
        Map<String, Object> filters = ctx.domainFilters();
        if (filters.isEmpty() || domainColumns.isEmpty()) {
            return null;
        }
        List<String> clauses = new ArrayList<>();
        for (Map.Entry<String, Object> entry : filters.entrySet()) {
            String col = domainColumns.get(entry.getKey());
            if (col == null) continue;
            Object rule = entry.getValue();
            if (rule == null) continue;
            if (rule instanceof Map<?, ?> opMap) {
                for (Map.Entry<?, ?> opEntry : opMap.entrySet()) {
                    String op = String.valueOf(opEntry.getKey()).trim().toLowerCase(Locale.ROOT);
                    Object val = opEntry.getValue();
                    switch (op) {
                        case "eq" -> {
                            clauses.add(col + " = ?");
                            params.add(val);
                        }
                        case "neq" -> {
                            clauses.add(col + " <> ?");
                            params.add(val);
                        }
                        case "in" -> {
                            if (val instanceof Collection<?> list && !list.isEmpty()) {
                                clauses.add(col + " IN (" + placeholders(list.size()) + ")");
                                params.addAll(list);
                            } else {
                                clauses.add("1 = 0");
                            }
                        }
                        case "not_in" -> {
                            if (val instanceof Collection<?> list && !list.isEmpty()) {
                                clauses.add(col + " NOT IN (" + placeholders(list.size()) + ")");
                                params.addAll(list);
                            }
                        }
                        case "lte" -> {
                            clauses.add(col + " <= ?");
                            params.add(val);
                        }
                        case "gte" -> {
                            clauses.add(col + " >= ?");
                            params.add(val);
                        }
                        default -> clauses.add("1 = 0");
                    }
                }
            } else if (rule instanceof Collection<?> list) {
                if (list.isEmpty()) {
                    clauses.add("1 = 0");
                } else {
                    clauses.add(col + " IN (" + placeholders(list.size()) + ")");
                    params.addAll(list);
                }
            } else {
                clauses.add(col + " = ?");
                params.add(rule);
            }
        }
        return clauses.isEmpty() ? null : "(" + String.join(" AND ", clauses) + ")";
    }

    private String buildAclClause(List<Object> params) {
        List<String> subjectChecks = new ArrayList<>();
        List<Object> subjectParams = new ArrayList<>();

        subjectChecks.add("(acl." + aclSubjectTypeColumn + " = 'user' AND acl." + aclSubjectIdColumn + " = ?)");
        subjectParams.add(ctx.userId());

        if (!ctx.roleIds().isEmpty()) {
            subjectChecks.add("(acl." + aclSubjectTypeColumn + " = 'role' AND acl." + aclSubjectIdColumn
                    + " IN (" + placeholders(ctx.roleIds().size()) + "))");
            subjectParams.addAll(ctx.roleIds());
        }
        if (!ctx.userGroupIds().isEmpty()) {
            subjectChecks.add("(acl." + aclSubjectTypeColumn + " = 'user_group' AND acl." + aclSubjectIdColumn
                    + " IN (" + placeholders(ctx.userGroupIds().size()) + "))");
            subjectParams.addAll(ctx.userGroupIds());
        }
        if (!ctx.ancestorNodeIds().isEmpty()) {
            subjectChecks.add("(acl." + aclSubjectTypeColumn + " = 'node' AND acl." + aclIncludeChildrenColumn
                    + " = TRUE AND acl." + aclSubjectIdColumn
                    + " IN (" + placeholders(ctx.ancestorNodeIds().size()) + "))");
            subjectParams.addAll(ctx.ancestorNodeIds());
        }
        if (!ctx.memberNodeIds().isEmpty()) {
            subjectChecks.add("(acl." + aclSubjectTypeColumn + " = 'node' AND acl." + aclIncludeChildrenColumn
                    + " = FALSE AND acl." + aclSubjectIdColumn
                    + " IN (" + placeholders(ctx.memberNodeIds().size()) + "))");
            subjectParams.addAll(ctx.memberNodeIds());
        }

        StringBuilder sb = new StringBuilder();
        sb.append("EXISTS (SELECT 1 FROM ").append(aclTable).append(" acl WHERE ")
                .append("acl.").append(aclTenantColumn).append(" = ? AND ")
                .append("acl.").append(aclResourceIdColumn).append(" = ").append(recordIdColumn).append(" AND (")
                .append(String.join(" OR ", subjectChecks))
                .append("))");
        params.add(ctx.tenantId());
        params.addAll(subjectParams);
        return sb.toString();
    }

    private static String placeholders(int count) {
        StringBuilder sb = new StringBuilder(Math.max(1, count * 2 - 1));
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append(',');
            sb.append('?');
        }
        return sb.toString();
    }

    private static String escapeLike(String prefix) {
        return prefix.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static String safeIdent(String ident, String label) {
        if (ident == null || ident.isBlank() || !SAFE_IDENT.matcher(ident.trim()).matches()) {
            throw new IllegalArgumentException("invalid SQL identifier for " + label + ": " + ident);
        }
        return ident.trim();
    }
}
