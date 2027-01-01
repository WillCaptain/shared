package org.twelve.aipp.authz.spring;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.twelve.aipp.AippFunctionAuthoritySpec;
import org.twelve.aipp.authz.AppAuthzEnvelope;
import org.twelve.aipp.authz.AuthzContextHolder;
import org.twelve.aipp.authz.DataScope;
import org.twelve.aipp.authz.DataScopeContext;
import org.twelve.aipp.authz.FunctionPointDescriptor;
import org.twelve.aipp.authz.RequireFunctionAuthority;
import org.twelve.aipp.host.AippProxyHeaders;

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
        String callerChannel = request.getHeader(AippProxyHeaders.CALLER_CHANNEL);
        if (callerChannel == null || callerChannel.isBlank()) {
            callerChannel = AuthzContextHolder.currentCallerChannel();
        }
        if (ann == null) {
            // Automatic defense-in-depth for unannotated AIPP tool endpoints (POST /api/tools/{name})
            // whenever a Host-issued AppAuthzEnvelope is attached, ensuring zero unmanaged tool blind spots
            // while keeping standalone non-envelope unit tests unaffected.
            String toolName = extractToolName(request);
            AppAuthzEnvelope envelope = AuthzContextHolder.currentEnvelope();
            if (toolName == null || envelope == null) {
                return true;
            }
            String expectedApp = !defaultAppId.isBlank() ? defaultAppId
                    : (envelope.appId() == null ? "" : envelope.appId().trim());
            String functionId = expectedApp.isBlank() ? toolName : expectedApp + "::" + toolName;
            AppAuthzEnvelope.Decision decision = envelope.evaluateForChannel(
                    expectedApp, functionId, false, callerChannel);
            if (!decision.allowed()) {
                writeDenied(response, functionId, decision.reason());
                return false;
            }
            DataScopeContext existingScope = AuthzContextHolder.currentDataScope();
            if (existingScope == null || !functionId.equals(existingScope.functionId())) {
                AuthzContextHolder.updateDataScope(envelope.resolveDataScope(functionId, DataScope.OWN));
            }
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
        AppAuthzEnvelope.Decision decision = envelope.evaluateForChannel(
                expectedApp, desc.functionId(), desc.requiresAuthority(), callerChannel);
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

    private static String extractToolName(HttpServletRequest request) {
        if (request == null || !"POST".equalsIgnoreCase(request.getMethod())) {
            return null;
        }
        String path = request.getServletPath();
        if (path == null || path.isBlank()) {
            path = request.getRequestURI();
        }
        if (path == null) {
            return null;
        }
        String prefix = "/api/tools/";
        int idx = path.indexOf(prefix);
        if (idx < 0) {
            return null;
        }
        String tail = path.substring(idx + prefix.length());
        if (tail.isBlank() || tail.indexOf('/') >= 0) {
            return null;
        }
        return tail.trim();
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
