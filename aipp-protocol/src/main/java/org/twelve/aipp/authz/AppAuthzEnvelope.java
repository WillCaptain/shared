package org.twelve.aipp.authz;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.twelve.aipp.AippFunctionAuthoritySpec;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compact per-App authorization envelope injected by the Host onto outbound AIPP requests
 * ({@code X-Ones-App-Authz}, wire schema {@code shared.app-authz-envelope/v1}).
 *
 * <p>Allows an AIPP's lightweight {@code HandlerInterceptor} to enforce {@code @RequireFunctionAuthority}
 * by {@code function_id} locally in-memory for both tool calls and native REST endpoints,
 * with zero network calls and zero dependency on {@code user-one}.
 */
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
        @JsonProperty("function_scopes") Map<String, DataScope> functionScopes,
        @JsonProperty("primary_node_id") String primaryNodeId,
        @JsonProperty("member_node_ids") List<String> memberNodeIds,
        @JsonProperty("ancestor_node_ids") List<String> ancestorNodeIds,
        @JsonProperty("role_ids") List<String> roleIds,
        @JsonProperty("readable_node_ids") List<String> readableNodeIds,
        @JsonProperty("readable_node_paths") List<String> readableNodePaths,
        @JsonProperty("node_resolution_mode") NodeResolutionMode resolutionMode,
        @JsonProperty("org_version") long orgVersion,
        @JsonProperty("policy_version") long policyVersion) {

    public static final String SCHEMA = "shared.app-authz-envelope/v1";
    public static final int MAX_JSON_BYTES = 16 * 1024;
    public static final int MAX_HEADER_CHARS = 24 * 1024;

    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public record Decision(boolean allowed, String reason) {
        public static Decision allow(String reason) { return new Decision(true, reason); }
        public static Decision deny(String reason) { return new Decision(false, reason); }
    }

    public AppAuthzEnvelope {
        if (!SCHEMA.equals(schema)) {
            throw new IllegalArgumentException("unsupported app authz envelope schema: " + schema);
        }
        if (tenantId == null || tenantId.isBlank()) {
            throw new IllegalArgumentException("tenant_id is required");
        }
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("user_id is required");
        }
        if (appId == null || appId.isBlank()) {
            throw new IllegalArgumentException("app_id is required");
        }
        orgType = (orgType == null || orgType.isBlank()) ? "enterprise" : orgType.trim();
        appDenyReason = appDenyReason == null ? "" : appDenyReason.trim();
        defaultToolPolicy = "allowlist".equalsIgnoreCase(defaultToolPolicy) ? "allowlist" : "open";
        allowedFunctionIds = allowedFunctionIds == null ? List.of() : List.copyOf(allowedFunctionIds);
        deniedFunctionIds = deniedFunctionIds == null ? List.of() : List.copyOf(deniedFunctionIds);
        functionScopes = functionScopes == null ? Map.of() : Map.copyOf(new LinkedHashMap<>(functionScopes));
        memberNodeIds = memberNodeIds == null ? List.of() : List.copyOf(memberNodeIds);
        ancestorNodeIds = ancestorNodeIds == null ? List.of() : List.copyOf(ancestorNodeIds);
        roleIds = roleIds == null ? List.of() : List.copyOf(roleIds);
        readableNodeIds = readableNodeIds == null ? List.of() : List.copyOf(readableNodeIds);
        readableNodePaths = readableNodePaths == null ? List.of() : List.copyOf(readableNodePaths);
        resolutionMode = resolutionMode == null ? NodeResolutionMode.IDS : resolutionMode;
    }

    /**
     * Evaluates whether the caller is authorized for {@code functionId}.
     * Precedence mirrors the authority compiler: app entitlement -> explicit deny -> explicit allow -> policy default.
     */
    public Decision evaluate(String functionId, boolean requiresAuthority) {
        if (!appAllowed) {
            return Decision.deny(appDenyReason.isEmpty()
                    ? AippFunctionAuthoritySpec.DENY_PLAN_ENTITLEMENT_REQUIRED : appDenyReason);
        }
        String canonical = normalizeFunctionId(functionId);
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

    /** Builds a {@link DataScopeContext} for {@code functionId} using envelope metadata. */
    public DataScopeContext resolveDataScope(String functionId, DataScope fallbackScope) {
        String canonical = normalizeFunctionId(functionId);
        DataScope scope = functionScopes.getOrDefault(canonical, fallbackScope == null ? DataScope.OWN : fallbackScope);
        return new DataScopeContext(
                DataScopeContext.SCHEMA,
                tenantId,
                orgType,
                userId,
                canonical,
                scope,
                true,
                resolutionMode,
                readableNodeIds,
                readableNodePaths,
                primaryNodeId,
                memberNodeIds,
                ancestorNodeIds,
                roleIds,
                orgVersion,
                policyVersion,
                Map.of());
    }

    public String encodeHeader() {
        try {
            byte[] jsonBytes = JSON.writeValueAsBytes(this);
            if (jsonBytes.length > MAX_JSON_BYTES) {
                throw new IllegalArgumentException(
                        "AppAuthzEnvelope exceeds maximum serialized size of " + MAX_JSON_BYTES + " bytes");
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
            byte[] jsonBytes = Base64.getUrlDecoder().decode(trimmed);
            if (jsonBytes.length > MAX_JSON_BYTES) {
                throw new IllegalArgumentException("decoded X-Ones-App-Authz exceeds size limit");
            }
            return JSON.readValue(new String(jsonBytes, StandardCharsets.UTF_8), AppAuthzEnvelope.class);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("malformed X-Ones-App-Authz header", e);
        }
    }

    private String normalizeFunctionId(String raw) {
        String clean = raw == null ? "" : raw.trim();
        if (clean.isEmpty()) return appId + "::";
        return clean.contains("::") ? clean : appId + "::" + clean;
    }
}
