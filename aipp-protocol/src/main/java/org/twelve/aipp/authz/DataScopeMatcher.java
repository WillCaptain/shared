package org.twelve.aipp.authz;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Pure, stateless matching helpers for enforcing {@link DataScopeContext} inside any AIPP
 * without calling back to the identity authority or org tree.
 */
public final class DataScopeMatcher {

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
        if (ctx == null || recordTenantId == null || !ctx.tenantId().equals(recordTenantId)) {
            return false;
        }
        if (ctx.scope() == DataScope.NONE) {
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
     * Checks whether an object-level resource ACL entry inside an AIPP grants visibility to the caller.
     *
     * <p>Cross-tenant entries and {@link DataScope#NONE} contexts are always rejected.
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
            case "node" -> includeChildren
                    ? ctx.ancestorNodeIds().contains(subjectId)
                    : ctx.memberNodeIds().contains(subjectId);
            default -> false;
        };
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
