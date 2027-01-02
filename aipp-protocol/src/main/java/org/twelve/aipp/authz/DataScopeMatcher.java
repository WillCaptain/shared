package org.twelve.aipp.authz;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure, stateless matching helpers for enforcing {@link DataScopeContext} inside any AIPP
 * without calling back to the identity authority or org tree.
 *
 * <p>Covers all 4 data-authorization layers: Tenant Hard Wall, Structural Scope (Org Tree &amp;
 * Reporting Line), Domain Attribute Constraints + Field Masking, and Resource-Level ACLs.
 */
public final class DataScopeMatcher {

    private static final List<String> SENSITIVITY_ORDER = List.of(
            "public", "internal", "confidential", "restricted");

    private DataScopeMatcher() {}

    /**
     * Checks whether a record owned by {@code (recordTenantId, recordOwnerId, recordNodeId, recordNodePath)}
     * is visible under the caller's resolved {@link DataScopeContext}.
     */
    public static boolean matchesScope(
            DataScopeContext ctx,
            String recordTenantId,
            String recordOwnerId,
            String recordNodeId,
            String recordNodePath) {
        return matchesScope(ctx, recordTenantId, recordOwnerId, recordNodeId, recordNodePath, null);
    }

    /**
     * Full 3-layer scope check: tenant wall + structural org/reporting scope + declarative domain
     * attribute constraints ({@code constraints.filters}).
     */
    public static boolean matchesScope(
            DataScopeContext ctx,
            String recordTenantId,
            String recordOwnerId,
            String recordNodeId,
            String recordNodePath,
            Map<String, ?> recordAttributes) {
        if (ctx == null || recordTenantId == null || !ctx.tenantId().equals(recordTenantId)) {
            return false;
        }
        if (ctx.scope() == DataScope.NONE) {
            return false;
        }
        if (!matchesDomainConstraints(ctx, recordAttributes)) {
            return false;
        }
        if (ctx.scope() == DataScope.ORG) {
            return true;
        }
        if (ctx.includeOwn() && recordOwnerId != null && ctx.userId().equals(recordOwnerId)) {
            return true;
        }
        if (ctx.scope() == DataScope.OWN) {
            return false;
        }
        if (recordOwnerId != null && !ctx.readableUserIds().isEmpty()
                && ctx.readableUserIds().contains(recordOwnerId)) {
            return true;
        }
        if (ctx.scope() == DataScope.DIRECT_REPORTS) {
            return false;
        }
        if (recordNodeId != null && !ctx.readableNodeIds().isEmpty()
                && ctx.readableNodeIds().contains(recordNodeId)) {
            return true;
        }
        if (ctx.resolutionMode() == NodeResolutionMode.IDS) {
            return false;
        }
        if (recordNodePath == null || recordNodePath.isBlank()) {
            return false;
        }
        for (String prefix : ctx.readableNodePaths()) {
            if (recordNodePath.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Evaluates declarative domain constraints against record attributes:
     * <ol>
     *   <li>Scoped deny clauses ({@code constraints.exclude_filters} / {@code exclude_filters_any})
     *       always take precedence — if ANY exclude clause matches all of its keys, access is denied.</li>
     *   <li>Allow clauses ({@code constraints.filters_any} OR {@code constraints.filters}) — when present,
     *       at least ONE clause must match all of its keys.</li>
     * </ol>
     * Supports operators {@code eq}, {@code neq}, {@code in}, {@code not_in}, {@code lte}, {@code gte},
     * {@code prefix}, {@code not_prefix}, plus scalar equality / list membership shorthand.
     * Fails closed when a constrained attribute is missing from the record.
     */
    public static boolean matchesDomainConstraints(DataScopeContext ctx, Map<String, ?> recordAttributes) {
        if (ctx == null) return false;
        List<Map<String, Object>> excludeClauses = ctx.excludeFilterClauses();
        if (!excludeClauses.isEmpty() && recordAttributes != null) {
            for (Map<String, Object> clause : excludeClauses) {
                if (matchesClause(clause, recordAttributes)) {
                    return false;
                }
            }
        }
        List<Map<String, Object>> allowClauses = ctx.domainFilterClauses();
        if (allowClauses.isEmpty()) return true;
        if (recordAttributes == null) return false;
        for (Map<String, Object> clause : allowClauses) {
            if (matchesClause(clause, recordAttributes)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns {@code true} when an allow filter clause in {@code ctx} explicitly constrains
     * {@code resourceIdKey} (e.g., {@code kb_key} or {@code world_id}) AND matches {@code recordAttributes}
     * without being excluded by any {@code exclude_filters} clause.
     *
     * <p>Allows centralized {@code user-one} resource grants to authorize access to otherwise
     * restricted resources without duplicating entries in a per-AIPP ACL table.
     */
    public static boolean matchesExplicitResourceGrant(
            DataScopeContext ctx, String resourceIdKey, Map<String, ?> recordAttributes) {
        if (ctx == null || resourceIdKey == null || resourceIdKey.isBlank() || recordAttributes == null) {
            return false;
        }
        if (ctx.scope() == DataScope.NONE) return false;
        for (Map<String, Object> ex : ctx.excludeFilterClauses()) {
            if (matchesClause(ex, recordAttributes)) return false;
        }
        for (Map<String, Object> clause : ctx.domainFilterClauses()) {
            if (clause.containsKey(resourceIdKey) && matchesClause(clause, recordAttributes)) {
                return true;
            }
        }
        for (Map<String, Object> clause : ctx.explicitAllowFilterClauses()) {
            if (clause.containsKey(resourceIdKey) && matchesClause(clause, recordAttributes)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Lightweight descriptor for an optional object-level participant/ACL entry evaluated in Layer 4.
     */
    public record AclSubject(String tenantId, String subjectType, String subjectId, boolean includeChildren) {}

    /**
     * Canonical 4-layer resource authorization helper shared across AIPPs:
     * Tenant Wall -> {@code DataScope.NONE} -> Domain Constraints ({@code exclude_filters} &amp; {@code filters}/{@code filters_any})
     * -> {@code isOrgAdmin()} / Structural {@code DataScope} / Optional Layer 4 participant ACL.
     */
    public static boolean matchesResource(
            DataScopeContext ctx,
            String recordTenantId,
            String recordOwnerId,
            String recordNodeId,
            String recordNodePath,
            Map<String, ?> recordAttributes,
            List<AclSubject> optionalParticipantAcls) {
        if (ctx == null || recordTenantId == null || !ctx.tenantId().equals(recordTenantId)) {
            return false;
        }
        if (ctx.scope() == DataScope.NONE) {
            return false;
        }
        if (!matchesDomainConstraints(ctx, recordAttributes)) {
            return false;
        }
        if (ctx.isOrgAdmin()) {
            return true;
        }
        if (matchesScope(ctx, recordTenantId, recordOwnerId, recordNodeId, recordNodePath, recordAttributes)) {
            return true;
        }
        if (optionalParticipantAcls != null) {
            for (AclSubject entry : optionalParticipantAcls) {
                if (entry != null && matchesAclEntry(
                        ctx, entry.tenantId(), entry.subjectType(), entry.subjectId(), entry.includeChildren())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean matchesClause(Map<String, Object> clause, Map<String, ?> recordAttributes) {
        if (clause == null || clause.isEmpty()) return true;
        if (recordAttributes == null) return false;
        for (Map.Entry<String, Object> entry : clause.entrySet()) {
            String key = entry.getKey();
            Object rule = entry.getValue();
            Object actual = recordAttributes.get(key);
            if (!matchesFilterRule(key, actual, rule)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a shallow copy of {@code record} with any fields listed in
     * {@code ctx.constraints().get("mask_fields")} redacted as {@code "***"}.
     */
    public static Map<String, Object> applyFieldMasking(DataScopeContext ctx, Map<String, Object> record) {
        if (record == null) return Map.of();
        if (ctx == null) return new LinkedHashMap<>(record);
        List<String> masked = ctx.maskedFields();
        if (masked.isEmpty()) return new LinkedHashMap<>(record);
        Map<String, Object> out = new LinkedHashMap<>(record);
        for (String field : masked) {
            if (out.containsKey(field) && out.get(field) != null) {
                out.put(field, "***");
            }
        }
        return out;
    }

    /**
     * Checks whether an object-level resource ACL entry inside an AIPP grants visibility to the caller.
     *
     * <p>Supports {@code user}, {@code role}, {@code node} (with {@code includeChildren}), and
     * {@code user_group}. Cross-tenant entries and {@link DataScope#NONE} contexts are always rejected.
     */
    public static boolean matchesAclEntry(
            DataScopeContext ctx,
            String aclTenantId,
            String subjectType,
            String subjectId,
            boolean includeChildren) {
        if (ctx == null || aclTenantId == null || !ctx.tenantId().equals(aclTenantId)) {
            return false;
        }
        if (ctx.scope() == DataScope.NONE || subjectType == null || subjectId == null || subjectId.isBlank()) {
            return false;
        }
        return switch (subjectType) {
            case "user" -> ctx.userId().equals(subjectId);
            case "role" -> ctx.roleIds().contains(subjectId);
            case "user_group" -> ctx.userGroupIds().contains(subjectId);
            case "node" -> includeChildren
                    ? ctx.ancestorNodeIds().contains(subjectId)
                    : ctx.memberNodeIds().contains(subjectId);
            default -> false;
        };
    }

    private static boolean matchesFilterRule(String key, Object actual, Object rule) {
        if (rule == null) return true;
        if (rule instanceof Map<?, ?> opMap) {
            if (opMap.isEmpty()) return true;
            for (Map.Entry<?, ?> opEntry : opMap.entrySet()) {
                String op = String.valueOf(opEntry.getKey()).trim().toLowerCase(Locale.ROOT);
                Object expected = opEntry.getValue();
                boolean ok = switch (op) {
                    case "eq" -> scalarEquals(actual, expected);
                    case "neq" -> !scalarEquals(actual, expected);
                    case "in" -> inCollection(actual, expected);
                    case "not_in" -> actual != null && !inCollection(actual, expected);
                    case "lte" -> compareOrdered(key, actual, expected) <= 0;
                    case "gte" -> compareOrdered(key, actual, expected) >= 0;
                    case "prefix" -> matchesPrefix(actual, expected);
                    case "not_prefix" -> actual != null && !matchesPrefix(actual, expected);
                    default -> false;
                };
                if (!ok) return false;
            }
            return true;
        }
        if (rule instanceof Collection<?>) {
            if (key.toLowerCase(Locale.ROOT).endsWith("_prefix")) {
                return matchesPrefix(actual, rule);
            }
            return inCollection(actual, rule);
        }
        if (key.toLowerCase(Locale.ROOT).endsWith("_prefix")) {
            return matchesPrefix(actual, rule);
        }
        if (key.toLowerCase(Locale.ROOT).startsWith("max_")) {
            return compareOrdered(key, actual, rule) <= 0;
        }
        return scalarEquals(actual, rule);
    }

    private static boolean matchesPrefix(Object actual, Object expected) {
        if (actual == null || expected == null) return false;
        String normActual = normalizePathPrefix(String.valueOf(actual));
        if (normActual.isEmpty()) return false;
        if (expected instanceof Collection<?> col) {
            for (Object item : col) {
                if (item != null) {
                    String p = normalizePathPrefix(String.valueOf(item));
                    if (!p.isEmpty() && (normActual.equalsIgnoreCase(p)
                            || normActual.toLowerCase(Locale.ROOT).startsWith(p.toLowerCase(Locale.ROOT) + "/"))) {
                        return true;
                    }
                }
            }
            return false;
        }
        String p = normalizePathPrefix(String.valueOf(expected));
        if (p.isEmpty()) return false;
        String lowA = normActual.toLowerCase(Locale.ROOT);
        String lowP = p.toLowerCase(Locale.ROOT);
        return lowA.equals(lowP) || lowA.startsWith(lowP + "/");
    }

    private static String normalizePathPrefix(String raw) {
        if (raw == null) return "";
        String t = raw.trim().replace('\\', '/');
        while (t.startsWith("/")) t = t.substring(1);
        while (t.endsWith("/")) t = t.substring(0, t.length() - 1);
        return t;
    }

    private static boolean scalarEquals(Object actual, Object expected) {
        if (actual == null || expected == null) return false;
        return String.valueOf(actual).trim().equalsIgnoreCase(String.valueOf(expected).trim());
    }

    private static boolean inCollection(Object actual, Object expected) {
        if (actual == null || !(expected instanceof Collection<?> col)) return false;
        String act = String.valueOf(actual).trim();
        for (Object item : col) {
            if (item != null && act.equalsIgnoreCase(String.valueOf(item).trim())) {
                return true;
            }
        }
        return false;
    }

    private static int compareOrdered(String key, Object actual, Object expected) {
        if (actual == null || expected == null) return Integer.MAX_VALUE;
        if (actual instanceof Number a && expected instanceof Number b) {
            return Double.compare(a.doubleValue(), b.doubleValue());
        }
        String aStr = String.valueOf(actual).trim().toLowerCase(Locale.ROOT);
        String bStr = String.valueOf(expected).trim().toLowerCase(Locale.ROOT);
        int aRank = SENSITIVITY_ORDER.indexOf(aStr);
        int bRank = SENSITIVITY_ORDER.indexOf(bStr);
        if (aRank >= 0 && bRank >= 0) {
            return Integer.compare(aRank, bRank);
        }
        try {
            return Double.compare(Double.parseDouble(aStr), Double.parseDouble(bStr));
        } catch (NumberFormatException ignored) {
            return aStr.compareTo(bStr);
        }
    }

    /**
     * Compacts materialized org-node paths by removing redundant descendant paths that are already
     * covered by a shorter ancestor prefix (e.g. {@code /root/rd/be/} covered by {@code /root/rd/}).
     */
    public static List<String> compactPaths(List<String> paths) {
        if (paths == null || paths.isEmpty()) {
            return List.of();
        }
        List<String> sorted = paths.stream()
                .filter(p -> p != null && !p.isBlank())
                .map(String::trim)
                .distinct()
                .sorted(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder()))
                .toList();
        List<String> compacted = new ArrayList<>();
        for (String candidate : sorted) {
            boolean covered = false;
            for (String existing : compacted) {
                if (candidate.startsWith(existing)) {
                    covered = true;
                    break;
                }
            }
            if (!covered) {
                compacted.add(candidate);
            }
        }
        return List.copyOf(compacted);
    }
}
