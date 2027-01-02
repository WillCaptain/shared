package org.twelve.aipp.authz;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.twelve.aipp.AippFunctionAuthoritySpec;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Compact per-App authorization envelope injected by the Host onto outbound AIPP requests
 * ({@code X-Ones-App-Authz}, wire schema {@code shared.app-authz-envelope/v1}).
 *
 * <p>Carries per-function data-scope rules ({@link FunctionScopeRule}) while deduplicating
 * identical node/path sets into {@code node_sets} referenced by {@code node_set_ref}. This keeps
 * functions strictly isolated (never unioning nodes across functions) while staying well within
 * HTTP header budgets even when dozens of functions share the same 60–200 UUID node set.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AppAuthzEnvelope(
        @JsonProperty("schema") String schema,
        @JsonProperty("tenant_id") String tenantId,
        @JsonProperty("org_type") String orgType,
        @JsonProperty("user_id") String userId,
        @JsonProperty("app_id") String appId,
        @JsonProperty("app_allowed") boolean appAllowed,
        @JsonProperty("app_deny_reason") String appDenyReason,
        @JsonProperty("default_tool_policy") String defaultToolPolicy,
        @JsonProperty("allowed_function_ids") List<String> allowedFunctionIds,
        @JsonProperty("denied_function_ids") List<String> deniedFunctionIds,
        @JsonProperty("function_rules") Map<String, FunctionScopeRule> functionRules,
        @JsonProperty("node_sets") Map<String, NodeSet> nodeSets,
        @JsonProperty("primary_node_id") String primaryNodeId,
        @JsonProperty("member_node_ids") List<String> memberNodeIds,
        @JsonProperty("ancestor_node_ids") List<String> ancestorNodeIds,
        @JsonProperty("role_ids") List<String> roleIds,
        @JsonProperty("org_version") long orgVersion,
        @JsonProperty("policy_version") long policyVersion,
        @JsonProperty("primary_node_path") String primaryNodePath,
        @JsonProperty("user_group_ids") List<String> userGroupIds,
        @JsonProperty("is_org_owner") Boolean orgOwner,
        @JsonProperty("admin_level") String adminLevel) {

    public static final String SCHEMA = "shared.app-authz-envelope/v1";
    public static final String DENY_APP_MISMATCH = "app_envelope_mismatch";
    public static final int MAX_JSON_BYTES = 64 * 1024;
    public static final int MAX_HEADER_CHARS = 48 * 1024;
    static final String GZIP_PREFIX = "gz.";
    static final int GZIP_THRESHOLD_BYTES = 20_000;

    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    public record Decision(boolean allowed, String reason) {
        public static Decision allow(String reason) { return new Decision(true, reason); }
        public static Decision deny(String reason) { return new Decision(false, reason); }
    }

    /** Deduplicated readable node/path set referenced by one or more {@link FunctionScopeRule}s. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record NodeSet(
            @JsonProperty("readable_node_ids") List<String> readableNodeIds,
            @JsonProperty("readable_node_paths") List<String> readableNodePaths) {
        public NodeSet {
            readableNodeIds = cleanList(readableNodeIds);
            readableNodePaths = cleanPaths(readableNodePaths);
        }

        public boolean isEmpty() {
            return readableNodeIds.isEmpty() && readableNodePaths.isEmpty();
        }
    }

    /** Per-function data-scope grant details preserved independently (never unioned across functions). */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record FunctionScopeRule(
            @JsonProperty("data_scope") DataScope scope,
            @JsonProperty("include_own") boolean includeOwn,
            @JsonProperty("node_resolution_mode") NodeResolutionMode resolutionMode,
            @JsonProperty("readable_node_ids") List<String> readableNodeIds,
            @JsonProperty("readable_node_paths") List<String> readableNodePaths,
            @JsonProperty("node_set_ref") String nodeSetRef,
            @JsonProperty("readable_user_ids") List<String> readableUserIds,
            @JsonProperty("constraints") Map<String, Object> constraints,
            @JsonProperty("agent_mode") String agentMode) {

        public FunctionScopeRule(
                DataScope scope,
                boolean includeOwn,
                NodeResolutionMode resolutionMode,
                List<String> readableNodeIds,
                List<String> readableNodePaths) {
            this(scope, includeOwn, resolutionMode, readableNodeIds, readableNodePaths,
                    null, List.of(), Map.of(), null);
        }

        public FunctionScopeRule(
                DataScope scope,
                boolean includeOwn,
                NodeResolutionMode resolutionMode,
                List<String> readableNodeIds,
                List<String> readableNodePaths,
                String nodeSetRef) {
            this(scope, includeOwn, resolutionMode, readableNodeIds, readableNodePaths,
                    nodeSetRef, List.of(), Map.of(), null);
        }

        public FunctionScopeRule {
            scope = scope == null ? DataScope.OWN : scope;
            resolutionMode = resolutionMode == null ? NodeResolutionMode.IDS : resolutionMode;
            readableNodeIds = cleanList(readableNodeIds);
            readableNodePaths = cleanPaths(readableNodePaths);
            nodeSetRef = (nodeSetRef == null || nodeSetRef.isBlank()) ? null : nodeSetRef.trim();
            readableUserIds = cleanList(readableUserIds);
            constraints = (constraints == null || constraints.isEmpty())
                    ? Map.of() : Map.copyOf(new LinkedHashMap<>(constraints));
            agentMode = (agentMode == null || agentMode.isBlank()
                    || AippFunctionAuthoritySpec.AGENT_MODE_INHERIT.equalsIgnoreCase(agentMode.trim()))
                    ? null : agentMode.trim().toLowerCase();
            if (scope == DataScope.NONE) {
                includeOwn = false;
                readableNodeIds = List.of();
                readableNodePaths = List.of();
                readableUserIds = List.of();
                nodeSetRef = null;
            }
        }
    }

    /** Convenience constructor (17 args) without explicit nodeSets, primaryNodePath, or userGroupIds. */
    public AppAuthzEnvelope(
            String schema,
            String tenantId,
            String orgType,
            String userId,
            String appId,
            boolean appAllowed,
            String appDenyReason,
            String defaultToolPolicy,
            List<String> allowedFunctionIds,
            List<String> deniedFunctionIds,
            Map<String, FunctionScopeRule> functionRules,
            String primaryNodeId,
            List<String> memberNodeIds,
            List<String> ancestorNodeIds,
            List<String> roleIds,
            long orgVersion,
            long policyVersion) {
        this(schema, tenantId, orgType, userId, appId, appAllowed, appDenyReason, defaultToolPolicy,
                allowedFunctionIds, deniedFunctionIds, functionRules, null,
                primaryNodeId, memberNodeIds, ancestorNodeIds, roleIds, orgVersion, policyVersion,
                null, List.of(), null, null);
    }

    /** Convenience constructor (18 args) with explicit nodeSets and optional primaryNodePath omitted. */
    public AppAuthzEnvelope(
            String schema,
            String tenantId,
            String orgType,
            String userId,
            String appId,
            boolean appAllowed,
            String appDenyReason,
            String defaultToolPolicy,
            List<String> allowedFunctionIds,
            List<String> deniedFunctionIds,
            Map<String, FunctionScopeRule> functionRules,
            Map<String, NodeSet> nodeSets,
            String primaryNodeId,
            List<String> memberNodeIds,
            List<String> ancestorNodeIds,
            List<String> roleIds,
            long orgVersion,
            long policyVersion) {
        this(schema, tenantId, orgType, userId, appId, appAllowed, appDenyReason, defaultToolPolicy,
                allowedFunctionIds, deniedFunctionIds, functionRules, nodeSets,
                primaryNodeId, memberNodeIds, ancestorNodeIds, roleIds, orgVersion, policyVersion,
                null, List.of(), null, null);
    }

    /** Convenience constructor (19 args) without userGroupIds. */
    public AppAuthzEnvelope(
            String schema,
            String tenantId,
            String orgType,
            String userId,
            String appId,
            boolean appAllowed,
            String appDenyReason,
            String defaultToolPolicy,
            List<String> allowedFunctionIds,
            List<String> deniedFunctionIds,
            Map<String, FunctionScopeRule> functionRules,
            Map<String, NodeSet> nodeSets,
            String primaryNodeId,
            List<String> memberNodeIds,
            List<String> ancestorNodeIds,
            List<String> roleIds,
            long orgVersion,
            long policyVersion,
            String primaryNodePath) {
        this(schema, tenantId, orgType, userId, appId, appAllowed, appDenyReason, defaultToolPolicy,
                allowedFunctionIds, deniedFunctionIds, functionRules, nodeSets,
                primaryNodeId, memberNodeIds, ancestorNodeIds, roleIds, orgVersion, policyVersion,
                primaryNodePath, List.of(), null, null);
    }

    /** Convenience constructor (20 args) without explicit orgOwner / adminLevel. */
    public AppAuthzEnvelope(
            String schema,
            String tenantId,
            String orgType,
            String userId,
            String appId,
            boolean appAllowed,
            String appDenyReason,
            String defaultToolPolicy,
            List<String> allowedFunctionIds,
            List<String> deniedFunctionIds,
            Map<String, FunctionScopeRule> functionRules,
            Map<String, NodeSet> nodeSets,
            String primaryNodeId,
            List<String> memberNodeIds,
            List<String> ancestorNodeIds,
            List<String> roleIds,
            long orgVersion,
            long policyVersion,
            String primaryNodePath,
            List<String> userGroupIds) {
        this(schema, tenantId, orgType, userId, appId, appAllowed, appDenyReason, defaultToolPolicy,
                allowedFunctionIds, deniedFunctionIds, functionRules, nodeSets,
                primaryNodeId, memberNodeIds, ancestorNodeIds, roleIds, orgVersion, policyVersion,
                primaryNodePath, userGroupIds, null, null);
    }

    public AppAuthzEnvelope {
        if (!SCHEMA.equals(schema)) {
            throw new IllegalArgumentException("unsupported app authz envelope schema: " + schema);
        }
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("tenant_id is required");
        }
        tenantId = tenantId.trim();
        if (tenantId.length() > 120 || !tenantId.matches("[A-Za-z0-9._:-]+")) {
            throw new IllegalArgumentException("invalid tenant_id");
        }
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("user_id is required");
        }
        userId = userId.trim();
        if (appId == null || appId.isBlank()) {
            throw new IllegalArgumentException("app_id is required");
        }
        appId = appId.trim();
        orgType = (orgType == null || orgType.isBlank()) ? "enterprise" : orgType.trim();
        if (!"personal".equals(orgType) && !"enterprise".equals(orgType) && !"space".equals(orgType)) {
            throw new IllegalArgumentException("unsupported org_type: " + orgType);
        }
        if (orgVersion < 0) {
            throw new IllegalArgumentException("org_version must be >= 0");
        }
        if (policyVersion < 0) {
            throw new IllegalArgumentException("policy_version must be >= 0");
        }
        primaryNodeId = (primaryNodeId == null || primaryNodeId.isBlank()) ? null : primaryNodeId.trim();
        primaryNodePath = normalizeOptionalPath(primaryNodePath);
        appDenyReason = appDenyReason == null ? "" : appDenyReason.trim();
        defaultToolPolicy = "allowlist".equalsIgnoreCase(defaultToolPolicy) ? "allowlist" : "open";
        allowedFunctionIds = cleanList(allowedFunctionIds);
        deniedFunctionIds = cleanList(deniedFunctionIds);
        memberNodeIds = cleanList(memberNodeIds);
        ancestorNodeIds = cleanList(ancestorNodeIds);
        roleIds = cleanList(roleIds);
        userGroupIds = cleanList(userGroupIds);
        adminLevel = (adminLevel == null || adminLevel.isBlank()) ? null : adminLevel.trim().toLowerCase();

        // Automatically compact repeated inline NodeSets into node_sets references while preserving
        // exact per-function independence, and validate every node_set_ref / PATH_PREFIX invariant.
        Map<String, NodeSet> resolvedSets = new LinkedHashMap<>();
        if (nodeSets != null) {
            for (Map.Entry<String, NodeSet> e : nodeSets.entrySet()) {
                if (e.getKey() == null || e.getKey().isBlank() || e.getValue() == null) continue;
                resolvedSets.put(e.getKey().trim(), e.getValue());
            }
        }
        Map<String, FunctionScopeRule> rawRules = functionRules == null ? Map.of() : functionRules;
        Map<NodeSet, String> reverseIndex = new LinkedHashMap<>();
        for (Map.Entry<String, NodeSet> e : resolvedSets.entrySet()) {
            if (e.getValue() != null && !e.getValue().isEmpty()) {
                reverseIndex.putIfAbsent(e.getValue(), e.getKey());
            }
        }
        Map<String, FunctionScopeRule> compactedRules = new LinkedHashMap<>();
        int nextRef = resolvedSets.size();
        for (Map.Entry<String, FunctionScopeRule> e : rawRules.entrySet()) {
            FunctionScopeRule rule = e.getValue();
            if (rule == null) continue;
            if (rule.nodeSetRef() != null) {
                NodeSet referenced = resolvedSets.get(rule.nodeSetRef());
                if (referenced == null) {
                    throw new IllegalArgumentException("unknown node_set_ref: " + rule.nodeSetRef());
                }
                validatePathPrefixRule(rule.scope(), rule.resolutionMode(), referenced.readableNodePaths());
                compactedRules.put(e.getKey(), rule);
                continue;
            }
            validatePathPrefixRule(rule.scope(), rule.resolutionMode(), rule.readableNodePaths());
            NodeSet candidate = new NodeSet(rule.readableNodeIds(), rule.readableNodePaths());
            if (candidate.isEmpty()) {
                compactedRules.put(e.getKey(), rule);
                continue;
            }
            String ref = reverseIndex.get(candidate);
            if (ref == null) {
                ref = "s" + (nextRef++);
                while (resolvedSets.containsKey(ref)) {
                    ref = "s" + (nextRef++);
                }
                resolvedSets.put(ref, candidate);
                reverseIndex.put(candidate, ref);
            }
            compactedRules.put(e.getKey(), new FunctionScopeRule(
                    rule.scope(), rule.includeOwn(), rule.resolutionMode(),
                    List.of(), List.of(), ref,
                    rule.readableUserIds(), rule.constraints(), rule.agentMode()));
        }
        functionRules = Map.copyOf(compactedRules);
        nodeSets = resolvedSets.isEmpty() ? Map.of() : Map.copyOf(resolvedSets);
    }

    /**
     * Evaluates whether the caller is authorized for {@code functionId}, enforcing that the envelope's
     * {@code app_id} matches {@code expectedAppId} (and any app prefix in {@code functionId}).
     */
    public Decision evaluateForApp(String expectedAppId, String functionId, boolean requiresAuthority) {
        if (expectedAppId != null && !expectedAppId.isBlank() && !expectedAppId.trim().equals(appId)) {
            return Decision.deny(DENY_APP_MISMATCH);
        }
        return evaluate(functionId, requiresAuthority);
    }

    /**
     * Evaluates function authorization plus caller-channel {@code agent_mode} guardrails
     * ({@code human_ui}, {@code interactive_agent}, {@code autonomous_agent}).
     */
    public Decision evaluateForChannel(
            String expectedAppId, String functionId, boolean requiresAuthority, String callerChannel) {
        Decision base = evaluateForApp(expectedAppId, functionId, requiresAuthority);
        if (!base.allowed()) return base;
        String channel = callerChannel == null ? "" : callerChannel.trim().toLowerCase();
        if (channel.isEmpty() || AippFunctionAuthoritySpec.CHANNEL_HUMAN_UI.equals(channel)) {
            return base;
        }
        FunctionScopeRule rule = functionRules.get(normalizeFunctionId(functionId));
        String mode = (rule == null || rule.agentMode() == null)
                ? AippFunctionAuthoritySpec.AGENT_MODE_INHERIT : rule.agentMode();
        if (AippFunctionAuthoritySpec.AGENT_MODE_HUMAN_ONLY.equals(mode)) {
            return Decision.deny(AippFunctionAuthoritySpec.DENY_HUMAN_ONLY);
        }
        if (AippFunctionAuthoritySpec.AGENT_MODE_DENY_AUTONOMOUS.equals(mode)
                && AippFunctionAuthoritySpec.CHANNEL_AUTONOMOUS_AGENT.equals(channel)) {
            return Decision.deny(AippFunctionAuthoritySpec.DENY_AUTONOMOUS_DENIED);
        }
        return base;
    }

    /**
     * Evaluates whether the caller is authorized for {@code functionId}.
     * Precedence mirrors the authority compiler: app_id match -> app entitlement -> explicit deny -> explicit allow -> policy default.
     */
    public Decision evaluate(String functionId, boolean requiresAuthority) {
        String raw = functionId == null ? "" : functionId.trim();
        int sep = raw.indexOf("::");
        if (sep > 0) {
            String targetApp = raw.substring(0, sep).trim();
            if (!targetApp.equals(appId)) {
                return Decision.deny(DENY_APP_MISMATCH);
            }
        }
        if (!appAllowed) {
            return Decision.deny(appDenyReason.isEmpty()
                    ? AippFunctionAuthoritySpec.DENY_PLAN_ENTITLEMENT_REQUIRED : appDenyReason);
        }
        String canonical = normalizeFunctionId(raw);
        if (deniedFunctionIds.contains(canonical) || deniedFunctionIds.contains(appId + "::*")) {
            return Decision.deny(AippFunctionAuthoritySpec.DENY_EXPLICIT_DENY);
        }
        if (allowedFunctionIds.contains(canonical) || allowedFunctionIds.contains(appId + "::*")) {
            return Decision.allow("explicit_allow");
        }
        if ("allowlist".equals(defaultToolPolicy)) {
            return Decision.deny(AippFunctionAuthoritySpec.DENY_ROLE_GRANT_REQUIRED);
        }
        if (requiresAuthority) {
            return Decision.deny(AippFunctionAuthoritySpec.DENY_GRANT_REQUIRED);
        }
        return Decision.allow("default_open");
    }

    /** True when the authority explicitly marks this principal as an organization owner or org-level admin. */
    public boolean isOrgAdmin() {
        if (Boolean.TRUE.equals(orgOwner)) return true;
        if (adminLevel == null) return false;
        return "org".equalsIgnoreCase(adminLevel) || "org_admin".equalsIgnoreCase(adminLevel);
    }

    /**
     * Builds a {@link DataScopeContext} strictly for {@code functionId} using only that function's
     * own {@link FunctionScopeRule} — never merging readable nodes or modes from other functions.
     */
    public DataScopeContext resolveDataScope(String functionId, DataScope fallbackScope) {
        String canonical = normalizeFunctionId(functionId);
        FunctionScopeRule rule = functionRules.get(canonical);
        if (rule == null && evaluate(canonical, false).allowed()) {
            rule = functionRules.get(appId + "::*");
        }
        if (rule != null) {
            List<String> nodeIds = rule.readableNodeIds();
            List<String> nodePaths = rule.readableNodePaths();
            if (rule.nodeSetRef() != null) {
                NodeSet set = nodeSets.get(rule.nodeSetRef());
                if (set != null) {
                    nodeIds = set.readableNodeIds();
                    nodePaths = set.readableNodePaths();
                } else {
                    nodeIds = List.of();
                    nodePaths = List.of();
                }
            }
            return new DataScopeContext(
                    DataScopeContext.SCHEMA,
                    tenantId,
                    orgType,
                    userId,
                    canonical,
                    rule.scope(),
                    rule.includeOwn(),
                    rule.resolutionMode(),
                    nodeIds,
                    nodePaths,
                    primaryNodeId,
                    memberNodeIds,
                    ancestorNodeIds,
                    roleIds,
                    orgVersion,
                    policyVersion,
                    mergePrincipalAdminMeta(rule.constraints()),
                    primaryNodePath,
                    userGroupIds,
                    rule.readableUserIds(),
                    rule.agentMode() == null ? AippFunctionAuthoritySpec.AGENT_MODE_INHERIT : rule.agentMode());
        }
        DataScope scope = fallbackScope == null ? DataScope.OWN : fallbackScope;
        if ("personal".equals(orgType) && scope != DataScope.NONE) {
            scope = DataScope.ORG;
        }
        // Without an explicit per-function rule, never grant node-scoped or subordinate access arbitrarily.
        if (scope == DataScope.NODE || scope == DataScope.SELF_NODE
                || scope == DataScope.CUSTOM_NODES || scope == DataScope.DIRECT_REPORTS) {
            scope = DataScope.OWN;
        }
        return new DataScopeContext(
                DataScopeContext.SCHEMA,
                tenantId,
                orgType,
                userId,
                canonical,
                scope,
                scope != DataScope.NONE,
                NodeResolutionMode.IDS,
                List.of(),
                List.of(),
                primaryNodeId,
                memberNodeIds,
                ancestorNodeIds,
                roleIds,
                orgVersion,
                policyVersion,
                mergePrincipalAdminMeta(Map.of()),
                primaryNodePath,
                userGroupIds,
                List.of(),
                AippFunctionAuthoritySpec.AGENT_MODE_INHERIT);
    }

    private Map<String, Object> mergePrincipalAdminMeta(Map<String, Object> base) {
        if (orgOwner == null && adminLevel == null) {
            return base == null ? Map.of() : base;
        }
        Map<String, Object> merged = new LinkedHashMap<>();
        if (base != null && !base.isEmpty()) {
            merged.putAll(base);
        }
        if (orgOwner != null && !merged.containsKey("is_org_owner")) {
            merged.put("is_org_owner", orgOwner);
        }
        if (adminLevel != null && !merged.containsKey("admin_level")) {
            merged.put("admin_level", adminLevel);
        }
        return Map.copyOf(merged);
    }

    public String encodeHeader() {
        try {
            byte[] jsonBytes = JSON.writeValueAsBytes(this);
            if (jsonBytes.length > MAX_JSON_BYTES) {
                throw new IllegalArgumentException(
                        "AppAuthzEnvelope exceeds maximum serialized size of " + MAX_JSON_BYTES + " bytes");
            }
            if (jsonBytes.length > GZIP_THRESHOLD_BYTES) {
                byte[] compressed = gzip(jsonBytes);
                if (compressed.length + GZIP_PREFIX.length() < jsonBytes.length) {
                    return GZIP_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(compressed);
                }
            }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(jsonBytes);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("failed to encode AppAuthzEnvelope", e);
        }
    }

    public static AppAuthzEnvelope decodeHeader(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            throw new IllegalArgumentException("X-Ones-App-Authz header is blank");
        }
        String trimmed = headerValue.trim();
        if (trimmed.length() > MAX_HEADER_CHARS) {
            throw new IllegalArgumentException("X-Ones-App-Authz header exceeds size limit");
        }
        try {
            byte[] jsonBytes;
            if (trimmed.startsWith(GZIP_PREFIX)) {
                byte[] compressed = Base64.getUrlDecoder().decode(trimmed.substring(GZIP_PREFIX.length()));
                jsonBytes = gunzipBounded(compressed, MAX_JSON_BYTES);
            } else {
                jsonBytes = Base64.getUrlDecoder().decode(trimmed);
                if (jsonBytes.length > MAX_JSON_BYTES) {
                    throw new IllegalArgumentException("decoded X-Ones-App-Authz exceeds size limit");
                }
            }
            return JSON.readValue(new String(jsonBytes, StandardCharsets.UTF_8), AppAuthzEnvelope.class);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("malformed X-Ones-App-Authz header", e);
        }
    }

    private static byte[] gzip(byte[] raw) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(256, raw.length / 4));
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(raw);
        }
        return out.toByteArray();
    }

    private static byte[] gunzipBounded(byte[] compressed, int maxBytes) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(maxBytes, Math.max(512, compressed.length * 4)));
        try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(compressed))) {
            byte[] buf = new byte[4096];
            int total = 0;
            int n;
            while ((n = gz.read(buf)) >= 0) {
                total += n;
                if (total > maxBytes) {
                    throw new IllegalArgumentException("decoded X-Ones-App-Authz exceeds size limit");
                }
                out.write(buf, 0, n);
            }
        }
        return out.toByteArray();
    }

    private String normalizeFunctionId(String raw) {
        String clean = raw == null ? "" : raw.trim();
        if (clean.isEmpty()) return appId + "::";
        return clean.contains("::") ? clean : appId + "::" + clean;
    }

    private static void validatePathPrefixRule(
            DataScope scope, NodeResolutionMode mode, List<String> paths) {
        if (mode == NodeResolutionMode.PATH_PREFIX
                && (scope == DataScope.SELF_NODE || scope == DataScope.NODE || scope == DataScope.CUSTOM_NODES)
                && (paths == null || paths.isEmpty())) {
            throw new IllegalArgumentException("readable_node_paths is required in path_prefix mode");
        }
    }

    private static List<String> cleanList(List<String> input) {
        if (input == null || input.isEmpty()) return List.of();
        return input.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private static List<String> cleanPaths(List<String> input) {
        if (input == null || input.isEmpty()) return List.of();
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

    private static String normalizeOptionalPath(String path) {
        if (path == null || path.isBlank()) return null;
        String trimmed = path.trim();
        if (!trimmed.startsWith("/") || !trimmed.endsWith("/") || trimmed.length() < 3) {
            throw new IllegalArgumentException("invalid primary_node_path: " + trimmed);
        }
        return trimmed;
    }
}
