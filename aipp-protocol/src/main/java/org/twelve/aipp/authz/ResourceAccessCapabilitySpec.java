package org.twelve.aipp.authz;

import java.util.List;
import java.util.Map;

/**
 * Public, provider-neutral resource-access grant capability owned by Ones shared protocol.
 *
 * <p>Allows any resource-bearing AIPP (e.g. knowledge bases, worlds, pipelines, folders) to open
 * an inline, resource-centric permission management modal directly from its own resource list via
 * {@code hostApi.hostInterface("shared.resource.access/v1")} without coupling to any concrete
 * authorization provider {@code app_id} (such as {@code user-one}).
 *
 * <p>Browser contract exported by the provider module:
 * <ul>
 *   <li>{@code openGrantDialog(hostApi, resourceSpec)} — opens a modal dialog scoped to one resource
 *       ({@code appId}, {@code resourceKey}, {@code resourceId}, {@code resourceLabel}, optional
 *       {@code visibility}/{@code visibilityOptions}/{@code onVisibilityChange}, and {@code presets}).</li>
 *   <li>{@code listResourceGrants(hostApi, resourceSpec)} — lists centralized grants referencing the resource.</li>
 *   <li>{@code grantResourceAccess(hostApi, request)} — persists a centralized resource-scoped grant.</li>
 *   <li>{@code revokeResourceAccess(hostApi, grantId)} — revokes a centralized grant by id.</li>
 * </ul>
 */
public final class ResourceAccessCapabilitySpec {

    public static final String INTERFACE_TYPE = "shared.resource.access/v1";
    public static final String RUNTIME_TOOL = "resource_access_runtime";
    public static final String LIST_GRANTS_TOOL = "policy_grants_list";
    public static final String GRANT_TOOL = "grant_permission";
    public static final String REVOKE_TOOL = "revoke_permission";
    public static final String ROLES_TOOL = "user_roles_list";
    public static final String ORG_TREE_TOOL = "org_tree";
    public static final String FIND_USER_TOOL = "find_user";
    public static final int SCHEMA_VERSION = 1;

    private ResourceAccessCapabilitySpec() {}

    public static Map<String, Object> effect(String appId, String moduleUrl) {
        if (appId == null || appId.isBlank()) {
            throw new IllegalArgumentException("app_id is required");
        }
        if (moduleUrl == null || moduleUrl.isBlank()) {
            throw new IllegalArgumentException("module_url is required");
        }
        return Map.of(
                "type", INTERFACE_TYPE,
                "payload", Map.of(
                        "schema_version", SCHEMA_VERSION,
                        "app_id", appId.trim(),
                        "module_url", moduleUrl.trim(),
                        "operations", List.of(
                                LIST_GRANTS_TOOL,
                                GRANT_TOOL,
                                REVOKE_TOOL,
                                ROLES_TOOL,
                                ORG_TREE_TOOL,
                                FIND_USER_TOOL)));
    }
}
