package org.twelve.aipp.authz.spring;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.twelve.aipp.AippFunctionAuthoritySpec;
import org.twelve.aipp.authz.AppAuthzEnvelope;
import org.twelve.aipp.authz.AuthzContextHolder;
import org.twelve.aipp.authz.DataScopeContext;
import org.twelve.aipp.authz.FunctionPointDescriptor;
import org.twelve.aipp.authz.RequireFunctionAuthority;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Lightweight Spring MVC {@link HandlerInterceptor} enforcing {@link RequireFunctionAuthority}
 * across both tool endpoints and native REST endpoints — with zero Spring AOP proxy pitfalls
 * and zero runtime dependency on {@code user-one}.
 */
public class AippFunctionAuthorityInterceptor implements HandlerInterceptor {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String defaultAppId;
    private final boolean requireEnvelope;

    public AippFunctionAuthorityInterceptor(String defaultAppId, boolean requireEnvelope) {
        this.defaultAppId = defaultAppId == null ? "" : defaultAppId.trim();
        this.requireEnvelope = requireEnvelope;
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler) throws Exception {
        if (!(handler instanceof HandlerMethod hm)) {
            return true;
        }
        RequireFunctionAuthority ann = hm.getMethodAnnotation(RequireFunctionAuthority.class);
        if (ann == null) {
            ann = hm.getBeanType().getAnnotation(RequireFunctionAuthority.class);
        }
        if (ann == null) {
            return true;
        }

        FunctionPointDescriptor desc = FunctionPointDescriptor.fromAnnotation(defaultAppId, ann);
        AppAuthzEnvelope envelope = AuthzContextHolder.currentEnvelope();
        if (envelope == null) {
            boolean hasHostIdentity = AuthzContextHolder.currentTenantId() != null;
            if (!requireEnvelope && !hasHostIdentity && !desc.requiresAuthority()) {
                return true;
            }
            writeDenied(response, desc.functionId(), AippFunctionAuthoritySpec.DENY_AUTHORITY_UNAVAILABLE);
            return false;
        }

        String expectedApp = !desc.appId().isBlank() ? desc.appId() : defaultAppId;
        AppAuthzEnvelope.Decision decision = envelope.evaluateForApp(
                expectedApp, desc.functionId(), desc.requiresAuthority());
        if (!decision.allowed()) {
            writeDenied(response, desc.functionId(), decision.reason());
            return false;
        }

        DataScopeContext existingScope = AuthzContextHolder.currentDataScope();
        if (desc.supportsDataScope()
                && (existingScope == null || !desc.functionId().equals(existingScope.functionId()))) {
            AuthzContextHolder.updateDataScope(envelope.resolveDataScope(desc.functionId(), desc.defaultDataScope()));
        }
        return true;
    }

    private static void writeDenied(HttpServletResponse response, String functionId, String reason) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", false);
        body.put("error", "function_authority_denied");
        body.put(AippFunctionAuthoritySpec.FIELD_FUNCTION_ID, functionId);
        body.put(AippFunctionAuthoritySpec.FIELD_REASON, reason);
        byte[] bytes = JSON.writeValueAsBytes(body);
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json");
        response.getOutputStream().write(bytes);
    }
}
