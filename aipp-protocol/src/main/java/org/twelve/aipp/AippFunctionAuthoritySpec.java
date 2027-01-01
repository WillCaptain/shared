package org.twelve.aipp;

/**
 * Provider-neutral function-authority wire contract.
 *
 * <p>This shared type intentionally contains constants only. Catalog ownership,
 * validation, grant evaluation, and persistence belong to the authority provider.
 */
public interface AippFunctionAuthoritySpec {

    String REGISTER_FUNCTION_TOOL = "register_function";
    String ASSIGN_FUNCTION_TOOL = "assign_function";
    String CHECK_FUNCTION_TOOL = "check_function";
    String CHECK_FUNCTIONS_TOOL = "check_functions";

    String FIELD_FUNCTION_ID = "function_id";
    String FIELD_APP_ID = "app_id";
    String FIELD_NAME = "name";
    String FIELD_KIND = "kind";
    String FIELD_GATES_APP = "gates_app";
    String FIELD_REQUIRES_AUTHORITY = "requires_authority";
    String FIELD_ALLOWED = "allowed";

    // v2 multi-tenant SaaS & DataScope wire fields
    String SCHEMA_VERSION_V2 = "2.0";
    String FIELD_SCHEMA_VERSION = "schema_version";
    String FIELD_GROUP_KEY = "group_key";
    String FIELD_RISK_LEVEL = "risk_level";
    String FIELD_SUPPORTS_DATA_SCOPE = "supports_data_scope";
    String FIELD_DEFAULT_DATA_SCOPE = "default_data_scope";
    String FIELD_REASON = "reason";
    String FIELD_DATA_SCOPE = "data_scope";
    String FIELD_INCLUDE_OWN = "include_own";
    String FIELD_NODE_RESOLUTION_MODE = "node_resolution_mode";
    String FIELD_READABLE_NODE_IDS = "readable_node_ids";
    String FIELD_READABLE_NODE_PATHS = "readable_node_paths";
    String FIELD_CONSTRAINTS = "constraints";
    String FIELD_APPS = "apps";
    String FIELD_PRINCIPAL_ORG = "principal_org";
    String FIELD_ORG_VERSION = "org_version";
    String FIELD_POLICY_VERSION = "policy_version";

    // v2.1 capability-tree sync, virtual groups, reporting line, agent channel & explainability fields
    String SYNC_FUNCTIONS_PATH = "/api/functions/sync";
    String FIELD_TREE_ROUTE_PATH = "tree_route_path";
    String FIELD_DATA_DIMENSIONS = "data_dimensions";
    String FIELD_LIFECYCLE_STATUS = "lifecycle_status";
    String FIELD_AGENT_MODE = "agent_mode";
    String FIELD_USER_GROUP_IDS = "user_group_ids";
    String FIELD_READABLE_USER_IDS = "readable_user_ids";
    String FIELD_MATCHED_GRANTS = "matched_grants";

    // Standard caller channels for agent_mode enforcement
    String CHANNEL_HUMAN_UI = "human_ui";
    String CHANNEL_INTERACTIVE_AGENT = "interactive_agent";
    String CHANNEL_AUTONOMOUS_AGENT = "autonomous_agent";

    // Standard agent_mode values
    String AGENT_MODE_INHERIT = "inherit";
    String AGENT_MODE_CONFIRM_REQUIRED = "confirm_required";
    String AGENT_MODE_APPROVE_MANAGER = "approve_manager";
    String AGENT_MODE_DENY_AUTONOMOUS = "deny_autonomous";
    String AGENT_MODE_HUMAN_ONLY = "human_only";

    // Standard denial reason codes
    String DENY_TENANT_SUSPENDED = "tenant_suspended";
    String DENY_NOT_ORG_MEMBER = "not_org_member";
    String DENY_PLAN_ENTITLEMENT_REQUIRED = "plan_entitlement_required";
    String DENY_EXPLICIT_DENY = "explicit_deny";
    String DENY_GRANT_REQUIRED = "grant_required";
    String DENY_ROLE_GRANT_REQUIRED = "role_grant_required";
    String DENY_APP_GATE_REQUIRED = "app_gate_required";
    String DENY_AUTHORITY_UNAVAILABLE = "function_authority_unavailable";
    String DENY_HUMAN_ONLY = "human_only_required";
    String DENY_AUTONOMOUS_DENIED = "autonomous_agent_denied";
    String DENY_APPROVAL_REQUIRED = "approval_required";
}
