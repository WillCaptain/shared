package org.twelve.aipp.authz;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Authoritative, per-invocation data-scope authorization context pushed by a Host to an AIPP.
 *
 * <p>Wire schema: {@code shared.data-scope-context/v1}. Consumers MUST fail closed if required
 * fields are missing or invalid, and MUST NOT allow model-supplied parameters to override
 * {@code tenantId}, {@code userId}, or resolved node scopes.
 */
public record DataScopeContext(
        @JsonProperty("schema") String schema,
        @JsonProperty("tenant_id") String tenantId,
        @JsonProperty("org_type") String orgType,
        @JsonProperty("user_id") String userId,
        @JsonProperty("function_id") String functionId,
        @JsonProperty("data_scope") DataScope scope,
        @JsonProperty("include_own") boolean includeOwn,
        @JsonProperty("node_resolution_mode") NodeResolutionMode resolutionMode,
        @JsonProperty("readable_node_ids") List<String> readableNodeIds,
        @JsonProperty("readable_node_paths") List<String> readableNodePaths,
        @JsonProperty("primary_node_id") String primaryNodeId,
        @JsonProperty("member_node_ids") List<String> memberNodeIds,
        @JsonProperty("ancestor_node_ids") List<String> ancestorNodeIds,
        @JsonProperty("role_ids") List<String> roleIds,
        @JsonProperty("org_version") long orgVersion,
        @JsonProperty("policy_version") long policyVersion,
        @JsonProperty("constraints") Map<String, Object> constraints,
        @JsonProperty("primary_node_path") String primaryNodePath,
        @JsonProperty("user_group_ids") List<String> userGroupIds,
        @JsonProperty("readable_user_ids") List<String> readableUserIds,
        @JsonProperty("agent_mode") String agentMode) {

    public static final String SCHEMA = "shared.data-scope-context/v1";
    public static final int MAX_JSON_BYTES = 16 * 1024;
    public static final int MAX_HEADER_CHARS = 24 * 1024;

    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public DataScopeContext(
            String schema,
            String tenantId,
            String orgType,
            String userId,
            String functionId,
            DataScope scope,
            boolean includeOwn,
            NodeResolutionMode resolutionMode,
            List<String> readableNodeIds,
            List<String> readableNodePaths,
            String primaryNodeId,
            List<String> memberNodeIds,
            List<String> ancestorNodeIds,
            List<String> roleIds,
            long orgVersion,
            long policyVersion,
            Map<String, Object> constraints) {
        this(schema, tenantId, orgType, userId, functionId, scope, includeOwn, resolutionMode,
                readableNodeIds, readableNodePaths, primaryNodeId, memberNodeIds, ancestorNodeIds,
                roleIds, orgVersion, policyVersion, constraints, null, List.of(), List.of(), "inherit");
    }

    public DataScopeContext(
            String schema,
            String tenantId,
            String orgType,
            String userId,
            String functionId,
            DataScope scope,
            boolean includeOwn,
            NodeResolutionMode resolutionMode,
            List<String> readableNodeIds,
            List<String> readableNodePaths,
            String primaryNodeId,
            List<String> memberNodeIds,
            List<String> ancestorNodeIds,
            List<String> roleIds,
            long orgVersion,
            long policyVersion,
            Map<String, Object> constraints,
            String primaryNodePath) {
        this(schema, tenantId, orgType, userId, functionId, scope, includeOwn, resolutionMode,
                readableNodeIds, readableNodePaths, primaryNodeId, memberNodeIds, ancestorNodeIds,
                roleIds, orgVersion, policyVersion, constraints, primaryNodePath,
                List.of(), List.of(), "inherit");
    }

    public DataScopeContext {
        if (!SCHEMA.equals(schema)) {
            throw new IllegalArgumentException("unsupported data-scope context schema: " + schema);
        }
        tenantId = requireNonBlank(tenantId, "tenant_id");
        if (tenantId.length() > 120 || !tenantId.matches("[A-Za-z0-9._:-]+")) {
            throw new IllegalArgumentException("invalid tenant_id");
        }
        orgType = (orgType == null || orgType.isBlank()) ? "enterprise" : orgType.trim();
        if (!"personal".equals(orgType) && !"enterprise".equals(orgType) && !"space".equals(orgType)) {
            throw new IllegalArgumentException("unsupported org_type: " + orgType);
        }
        userId = requireNonBlank(userId, "user_id");
        functionId = functionId == null ? "" : functionId.trim();
        if (scope == null) {
            throw new IllegalArgumentException("data_scope is required");
        }
        resolutionMode = resolutionMode == null ? NodeResolutionMode.IDS : resolutionMode;
        readableNodeIds = cleanList(readableNodeIds);
        readableNodePaths = cleanPaths(readableNodePaths);
        primaryNodeId = primaryNodeId == null || primaryNodeId.isBlank() ? null : primaryNodeId.trim();
        primaryNodePath = normalizeOptionalPath(primaryNodePath);
        memberNodeIds = cleanList(memberNodeIds);
        ancestorNodeIds = cleanList(ancestorNodeIds);
        roleIds = cleanList(roleIds);
        userGroupIds = cleanList(userGroupIds);
        readableUserIds = cleanList(readableUserIds);
        agentMode = (agentMode == null || agentMode.isBlank()) ? "inherit" : agentMode.trim().toLowerCase();
        if (orgVersion < 0) {
            throw new IllegalArgumentException("org_version must be >= 0");
        }
        if (policyVersion < 0) {
            throw new IllegalArgumentException("policy_version must be >= 0");
        }
        constraints = constraints == null ? Map.of() : Map.copyOf(new LinkedHashMap<>(constraints));
        if (scope == DataScope.NONE) {
            includeOwn = false;
            readableNodeIds = List.of();
            readableNodePaths = List.of();
            readableUserIds = List.of();
        }
        if (resolutionMode == NodeResolutionMode.PATH_PREFIX
                && (scope == DataScope.SELF_NODE || scope == DataScope.NODE || scope == DataScope.CUSTOM_NODES)
                && readableNodePaths.isEmpty()) {
            throw new IllegalArgumentException("readable_node_paths is required in path_prefix mode");
        }
    }

    /** Returns declared masked field names from {@code constraints.mask_fields}, if any. */
    public List<String> maskedFields() {
        Object raw = constraints.get("mask_fields");
        if (!(raw instanceof List<?> list) || list.isEmpty()) return List.of();
        return list.stream()
                .filter(v -> v != null && !String.valueOf(v).isBlank())
                .map(v -> String.valueOf(v).trim())
                .distinct()
                .toList();
    }

    /** Returns declarative attribute filters from {@code constraints.filters}, if any. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> domainFilters() {
        Object raw = constraints.get("filters");
        if (raw instanceof Map<?, ?> m && !m.isEmpty()) {
            Map<String, Object> copy = new LinkedHashMap<>();
            m.forEach((k, v) -> {
                if (k != null && !String.valueOf(k).isBlank()) copy.put(String.valueOf(k).trim(), v);
            });
            return Map.copyOf(copy);
        }
        return Map.of();
    }

    /**
     * Returns disjunctive (OR) declarative allow filter clauses from {@code constraints.filters_any},
     * falling back to a single-element list containing {@link #domainFilters()} when present.
     */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> domainFilterClauses() {
        Object raw = constraints.get("filters_any");
        if (raw instanceof List<?> list && !list.isEmpty()) {
            List<Map<String, Object>> clauses = new java.util.ArrayList<>();
            for (Object item : list) {
                if (item instanceof Map<?, ?> m && !m.isEmpty()) {
                    Map<String, Object> copy = new LinkedHashMap<>();
                    m.forEach((k, v) -> {
                        if (k != null && !String.valueOf(k).isBlank()) copy.put(String.valueOf(k).trim(), v);
                    });
                    if (!copy.isEmpty()) clauses.add(Map.copyOf(copy));
                }
            }
            if (!clauses.isEmpty()) return List.copyOf(clauses);
        }
        Map<String, Object> single = domainFilters();
        return single.isEmpty() ? List.of() : List.of(single);
    }

    /**
     * Returns explicit resource-grant allow clauses preserved when an unfiltered baseline grant
     * merged with one or more resource-scoped allow grants ({@code constraints.explicit_allow_filters_any}
     * or {@code constraints.explicit_allow_filters}), enabling AIPPs to unlock restricted or
     * cross-department resources via {@link DataScopeMatcher#matchesExplicitResourceGrant}.
     */
    public List<Map<String, Object>> explicitAllowFilterClauses() {
        List<Map<String, Object>> clauses = new java.util.ArrayList<>();
        Object rawAny = constraints.get("explicit_allow_filters_any");
        if (rawAny instanceof List<?> list && !list.isEmpty()) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> m && !m.isEmpty()) {
                    Map<String, Object> copy = new LinkedHashMap<>();
                    m.forEach((k, v) -> {
                        if (k != null && !String.valueOf(k).isBlank()) copy.put(String.valueOf(k).trim(), v);
                    });
                    if (!copy.isEmpty()) clauses.add(Map.copyOf(copy));
                }
            }
        }
        Object rawSingle = constraints.get("explicit_allow_filters");
        if (rawSingle instanceof Map<?, ?> m && !m.isEmpty()) {
            Map<String, Object> copy = new LinkedHashMap<>();
            m.forEach((k, v) -> {
                if (k != null && !String.valueOf(k).isBlank()) copy.put(String.valueOf(k).trim(), v);
            });
            if (!copy.isEmpty()) clauses.add(Map.copyOf(copy));
        }
        return clauses.isEmpty() ? List.of() : List.copyOf(clauses);
    }

    /**
     * Returns disjunctive (OR) declarative deny/exclude filter clauses from
     * {@code constraints.exclude_filters_any} or {@code constraints.exclude_filters}, if any.
     */
    public List<Map<String, Object>> excludeFilterClauses() {
        List<Map<String, Object>> clauses = new java.util.ArrayList<>();
        Object rawAny = constraints.get("exclude_filters_any");
        if (rawAny instanceof List<?> list && !list.isEmpty()) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> m && !m.isEmpty()) {
                    Map<String, Object> copy = new LinkedHashMap<>();
                    m.forEach((k, v) -> {
                        if (k != null && !String.valueOf(k).isBlank()) copy.put(String.valueOf(k).trim(), v);
                    });
                    if (!copy.isEmpty()) clauses.add(Map.copyOf(copy));
                }
            }
        }
        Object rawSingle = constraints.get("exclude_filters");
        if (rawSingle instanceof Map<?, ?> m && !m.isEmpty()) {
            Map<String, Object> copy = new LinkedHashMap<>();
            m.forEach((k, v) -> {
                if (k != null && !String.valueOf(k).isBlank()) copy.put(String.valueOf(k).trim(), v);
            });
            if (!copy.isEmpty()) clauses.add(Map.copyOf(copy));
        }
        return clauses.isEmpty() ? List.of() : List.copyOf(clauses);
    }

    /** Canonical admin level propagated from the authority ({@code org_admin}, {@code node_admin}, or {@code none}). */
    public String adminLevel() {
        if (Boolean.TRUE.equals(constraints.get("is_org_owner"))) {
            return "org_admin";
        }
        Object raw = constraints.get("admin_level");
        if (raw == null) return "none";
        String norm = String.valueOf(raw).trim().toLowerCase(java.util.Locale.ROOT);
        if ("org".equals(norm) || "org_admin".equals(norm)) return "org_admin";
        if ("node".equals(norm) || "node_admin".equals(norm)) return "node_admin";
        return "none";
    }

    /** True when the authority explicitly marks this principal as an organization owner or org-level admin. */
    public boolean isOrgAdmin() {
        return "org_admin".equals(adminLevel());
    }

    /** Convenience factory for a minimal own-only scope (e.g., v1 fallback or personal owner). */
    public static DataScopeContext ownOnly(String tenantId, String orgType, String userId, String functionId) {
        return new DataScopeContext(
                SCHEMA, tenantId, orgType, userId, functionId,
                DataScope.OWN, true, NodeResolutionMode.IDS,
                List.of(), List.of(), null, List.of(), List.of(), List.of(),
                0L, 0L, Map.of());
    }

    public String toJson() {
        try {
            byte[] bytes = JSON.writeValueAsBytes(this);
            if (bytes.length > MAX_JSON_BYTES) {
                throw new IllegalArgumentException("DataScopeContext exceeds max size of " + MAX_JSON_BYTES + " bytes");
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize DataScopeContext", e);
        }
    }

    public String encodeHeader() {
        byte[] bytes = toJson().getBytes(StandardCharsets.UTF_8);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static DataScopeContext fromJson(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new IllegalArgumentException("data-scope context JSON is required");
        }
        byte[] bytes = rawJson.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_JSON_BYTES) {
            throw new IllegalArgumentException("data-scope context exceeds max bytes");
        }
        try {
            return JSON.readValue(bytes, DataScopeContext.class);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            Throwable cause = e.getCause();
            if (cause instanceof IllegalArgumentException iae) {
                throw iae;
            }
            throw new IllegalArgumentException("invalid data-scope context JSON", e);
        }
    }

    public static DataScopeContext decodeHeader(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            throw new IllegalArgumentException("X-Ones-Authz-Context header is required");
        }
        String trimmed = headerValue.trim();
        if (trimmed.length() > MAX_HEADER_CHARS) {
            throw new IllegalArgumentException("X-Ones-Authz-Context header exceeds max length");
        }
        byte[] decoded;
        try {
            decoded = Base64.getUrlDecoder().decode(trimmed);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("invalid Base64URL in X-Ones-Authz-Context", e);
        }
        if (decoded.length > MAX_JSON_BYTES) {
            throw new IllegalArgumentException("decoded X-Ones-Authz-Context exceeds max bytes");
        }
        return fromJson(new String(decoded, StandardCharsets.UTF_8));
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }

    private static List<String> cleanList(List<String> input) {
        if (input == null || input.isEmpty()) {
            return List.of();
        }
        return input.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private static String normalizeOptionalPath(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        String trimmed = path.trim();
        if (!trimmed.startsWith("/") || !trimmed.endsWith("/") || trimmed.length() < 3) {
            throw new IllegalArgumentException("invalid primary_node_path: " + trimmed);
        }
        return trimmed;
    }

    private static List<String> cleanPaths(List<String> input) {
        if (input == null || input.isEmpty()) {
            return List.of();
        }
        return input.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .peek(path -> {
                    if (!path.startsWith("/") || !path.endsWith("/") || path.length() < 3) {
                        throw new IllegalArgumentException("invalid materialized path: " + path);
                    }
                })
                .distinct()
                .toList();
    }
}
