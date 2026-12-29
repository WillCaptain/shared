package org.twelve.aipp.userprofile;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Provider-neutral organization role and assignee resolution capability.
 * Consumers (entitir, eai-one, sting-one, etc.) depend on these tool names,
 * never on a provider {@code app_id} or URL.
 *
 * <p>Normative spec: {@code aipp-protocol/spec/org-roles-assignees.md}.
 */
public final class OrgAssigneeCapabilitySpec {
    public static final String ROLES_LIST_TOOL = "user_roles_list";
    public static final String ROLE_UPSERT_TOOL = "user_role_upsert";
    public static final String ROLE_ASSIGN_TOOL = "user_role_assign";
    public static final String RESOLVE_ASSIGNEES_TOOL = "resolve_assignees";

    public static final String RELATION_DIRECT_MANAGER = "direct_manager";
    public static final Set<String> SUPPORTED_RELATIONS = Set.of(RELATION_DIRECT_MANAGER);

    private OrgAssigneeCapabilitySpec() {}

    public static Map<String, Object> resolveRequest(
            String orgId,
            List<String> userIds,
            List<String> roleIds,
            String departmentId,
            String relation,
            String subjectUserId) {
        Map<String, Object> req = new LinkedHashMap<>();
        if (orgId != null && !orgId.isBlank()) req.put("org_id", orgId.trim());
        if (userIds != null && !userIds.isEmpty()) req.put("user_ids", List.copyOf(userIds));
        if (roleIds != null && !roleIds.isEmpty()) req.put("role_ids", List.copyOf(roleIds));
        if (departmentId != null && !departmentId.isBlank()) req.put("department_id", departmentId.trim());
        if (relation != null && !relation.isBlank()) {
            String rel = relation.trim().toLowerCase();
            if (!SUPPORTED_RELATIONS.contains(rel)) {
                throw new IllegalArgumentException("Unsupported assignee relation: " + relation);
            }
            req.put("relation", rel);
        }
        if (subjectUserId != null && !subjectUserId.isBlank()) req.put("subject_user_id", subjectUserId.trim());
        return req;
    }

    public static void assertValidResolveResponse(Map<String, ?> response) {
        if (response == null) throw new IllegalArgumentException("resolve_assignees response must not be null");
        Object assignees = response.get("assignees");
        if (!(assignees instanceof Collection<?> list)) {
            throw new IllegalArgumentException("resolve_assignees response requires assignees[]");
        }
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> row)) {
                throw new IllegalArgumentException("Each assignee must be an object");
            }
            if (text(row.get("user_id")).isBlank()) {
                throw new IllegalArgumentException("Each assignee requires user_id");
            }
        }
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
