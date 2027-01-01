package org.twelve.aipp.authz;

import org.twelve.aipp.AippFunctionAuthoritySpec;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable metadata descriptor of a declared function authority point.
 */
public record FunctionPointDescriptor(
        String functionId,
        String appId,
        String name,
        String kind,
        String title,
        String groupKey,
        String riskLevel,
        boolean requiresAuthority,
        boolean gatesApp,
        boolean supportsDataScope,
        DataScope defaultDataScope,
        String treeRoutePath,
        String dataDimensionsJson) {

    public FunctionPointDescriptor(
            String functionId,
            String appId,
            String name,
            String kind,
            String title,
            String groupKey,
            String riskLevel,
            boolean requiresAuthority,
            boolean gatesApp,
            boolean supportsDataScope,
            DataScope defaultDataScope) {
        this(functionId, appId, name, kind, title, groupKey, riskLevel,
                requiresAuthority, gatesApp, supportsDataScope, defaultDataScope, "", "");
    }

    public static FunctionPointDescriptor fromAnnotation(String fallbackAppId, RequireFunctionAuthority ann) {
        if (ann == null) throw new IllegalArgumentException("annotation is required");
        String rawId = trim(ann.id());
        if (rawId.isEmpty()) throw new IllegalArgumentException("@RequireFunctionAuthority.id must not be blank");

        String resolvedApp = !trim(ann.appId()).isEmpty() ? trim(ann.appId()) : trim(fallbackAppId);
        String name;
        String canonicalId;
        int sep = rawId.indexOf("::");
        if (sep > 0) {
            resolvedApp = rawId.substring(0, sep).trim();
            name = rawId.substring(sep + 2).trim();
            canonicalId = resolvedApp + "::" + name;
        } else {
            if (resolvedApp.isEmpty()) {
                throw new IllegalArgumentException("appId is required when @RequireFunctionAuthority.id is bare: " + rawId);
            }
            name = rawId;
            canonicalId = resolvedApp + "::" + name;
        }
        String kind = trim(ann.kind()).isEmpty() ? "action" : trim(ann.kind());
        String title = trim(ann.title()).isEmpty() ? name : trim(ann.title());
        String group = trim(ann.group());
        String risk = trim(ann.risk()).isEmpty() ? "read" : trim(ann.risk());
        DataScope scope = ann.defaultDataScope() == null ? DataScope.OWN : ann.defaultDataScope();
        return new FunctionPointDescriptor(
                canonicalId, resolvedApp, name, kind, title, group, risk,
                ann.requiresAuthority(), ann.gatesApp(), ann.supportsDataScope(), scope,
                trim(ann.treeRoute()), trim(ann.dataDimensionsJson()));
    }

    /** Produces the wire map consumed by Host {@code FunctionAuthorityClient.registerRequired(...)}. */
    public Map<String, Object> toWireMap() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put(AippFunctionAuthoritySpec.FIELD_FUNCTION_ID, functionId);
        out.put(AippFunctionAuthoritySpec.FIELD_APP_ID, appId);
        out.put(AippFunctionAuthoritySpec.FIELD_NAME, name);
        out.put(AippFunctionAuthoritySpec.FIELD_KIND, kind);
        out.put("title", title);
        if (!groupKey.isEmpty()) {
            out.put(AippFunctionAuthoritySpec.FIELD_GROUP_KEY, groupKey);
        }
        out.put(AippFunctionAuthoritySpec.FIELD_RISK_LEVEL, riskLevel);
        out.put(AippFunctionAuthoritySpec.FIELD_REQUIRES_AUTHORITY, requiresAuthority);
        out.put(AippFunctionAuthoritySpec.FIELD_GATES_APP, gatesApp);
        out.put(AippFunctionAuthoritySpec.FIELD_SUPPORTS_DATA_SCOPE, supportsDataScope);
        out.put(AippFunctionAuthoritySpec.FIELD_DEFAULT_DATA_SCOPE, defaultDataScope.wire());
        if (treeRoutePath != null && !treeRoutePath.isBlank()) {
            out.put(AippFunctionAuthoritySpec.FIELD_TREE_ROUTE_PATH, treeRoutePath);
        }
        if (dataDimensionsJson != null && !dataDimensionsJson.isBlank()) {
            out.put(AippFunctionAuthoritySpec.FIELD_DATA_DIMENSIONS, dataDimensionsJson);
        }
        return out;
    }

    private static String trim(String v) {
        return v == null ? "" : v.trim();
    }
}
