package org.twelve.aipp.authz.spring;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;
import org.twelve.aipp.authz.AppAuthzEnvelope;
import org.twelve.aipp.authz.AuthzContextHolder;
import org.twelve.aipp.authz.DataScopeContext;
import org.twelve.aipp.host.AippProxyHeaders;

import java.io.IOException;

/**
 * Shared Servlet filter auto-configured into every Spring Web AIPP.
 *
 * <p>Extracts Host-injected {@code X-Ones-User-Id}, {@code X-Ones-Org-Id},
 * {@code X-Ones-Authz-Context}, and {@code X-Ones-App-Authz}, fails closed on
 * malformed or conflicting headers, and binds {@link AuthzContextHolder}.
 */
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class AippAuthzContextFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String userId = trim(request.getHeader(AippProxyHeaders.USER_ID));
        String orgId = trim(request.getHeader(AippProxyHeaders.ORG_ID));
        String rawScope = trim(request.getHeader(AippProxyHeaders.AUTHZ_CONTEXT));
        String rawEnvelope = trim(request.getHeader(AippProxyHeaders.APP_AUTHZ));
        String callerChannel = trim(request.getHeader(AippProxyHeaders.CALLER_CHANNEL));

        DataScopeContext dataScope = null;
        if (!rawScope.isEmpty()) {
            try {
                dataScope = DataScopeContext.decodeHeader(rawScope);
            } catch (IllegalArgumentException bad) {
                response.sendError(HttpServletResponse.SC_BAD_REQUEST, "invalid X-Ones-Authz-Context");
                return;
            }
            if (!userId.isEmpty() && !userId.equals(dataScope.userId())) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "authz context user_id mismatch");
                return;
            }
            if (!orgId.isEmpty() && !orgId.equals(dataScope.tenantId())) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "authz context tenant_id mismatch");
                return;
            }
            if (userId.isEmpty()) userId = dataScope.userId();
            if (orgId.isEmpty()) orgId = dataScope.tenantId();
        }

        AppAuthzEnvelope envelope = null;
        if (!rawEnvelope.isEmpty()) {
            try {
                envelope = AppAuthzEnvelope.decodeHeader(rawEnvelope);
            } catch (IllegalArgumentException bad) {
                response.sendError(HttpServletResponse.SC_BAD_REQUEST, "invalid X-Ones-App-Authz");
                return;
            }
            if (!userId.isEmpty() && !userId.equals(envelope.userId())) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "app authz user_id mismatch");
                return;
            }
            if (!orgId.isEmpty() && !orgId.equals(envelope.tenantId())) {
                response.sendError(HttpServletResponse.SC_FORBIDDEN, "app authz tenant_id mismatch");
                return;
            }
            if (userId.isEmpty()) userId = envelope.userId();
            if (orgId.isEmpty()) orgId = envelope.tenantId();
        }

        try (var ignored = AuthzContextHolder.bind(userId, orgId, dataScope, envelope, callerChannel)) {
            filterChain.doFilter(request, response);
        }
    }

    private static String trim(String v) {
        return v == null ? "" : v.trim();
    }
}
