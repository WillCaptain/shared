package org.twelve.aipp.authz;

/**
 * Shared thread-bound holder for Host-verified user, tenant, {@link DataScopeContext}, and
 * {@link AppAuthzEnvelope}. Replaces per-AIPP duplicate ThreadLocal wrappers while keeping
 * zero dependency on {@code user-one}.
 */
public final class AuthzContextHolder {

    private static final ThreadLocal<RequestAuthzContext> CURRENT = new ThreadLocal<>();

    private AuthzContextHolder() {}

    public record RequestAuthzContext(
            String userId,
            String tenantId,
            DataScopeContext dataScope,
            AppAuthzEnvelope appEnvelope,
            String callerChannel) {

        /** Backward-compatible 4-arg constructor without caller channel. */
        public RequestAuthzContext(
                String userId,
                String tenantId,
                DataScopeContext dataScope,
                AppAuthzEnvelope appEnvelope) {
            this(userId, tenantId, dataScope, appEnvelope, null);
        }

        public String ownerNodeId() {
            if (dataScope != null && dataScope.primaryNodeId() != null && !dataScope.primaryNodeId().isBlank()) {
                return dataScope.primaryNodeId();
            }
            if (appEnvelope != null && appEnvelope.primaryNodeId() != null && !appEnvelope.primaryNodeId().isBlank()) {
                return appEnvelope.primaryNodeId();
            }
            return null;
        }

        public String ownerNodePath() {
            if (dataScope != null && dataScope.primaryNodePath() != null && !dataScope.primaryNodePath().isBlank()) {
                return dataScope.primaryNodePath();
            }
            if (appEnvelope != null && appEnvelope.primaryNodePath() != null && !appEnvelope.primaryNodePath().isBlank()) {
                return appEnvelope.primaryNodePath();
            }
            return null;
        }
    }

    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override void close();
    }

    public static RequestAuthzContext current() {
        return CURRENT.get();
    }

    public static String currentUserId() {
        RequestAuthzContext ctx = CURRENT.get();
        return ctx == null ? null : ctx.userId();
    }

    public static String currentTenantId() {
        RequestAuthzContext ctx = CURRENT.get();
        return ctx == null ? null : ctx.tenantId();
    }

    public static DataScopeContext currentDataScope() {
        RequestAuthzContext ctx = CURRENT.get();
        return ctx == null ? null : ctx.dataScope();
    }

    public static AppAuthzEnvelope currentEnvelope() {
        RequestAuthzContext ctx = CURRENT.get();
        return ctx == null ? null : ctx.appEnvelope();
    }

    public static String currentCallerChannel() {
        RequestAuthzContext ctx = CURRENT.get();
        return ctx == null ? null : ctx.callerChannel();
    }

    public static String currentOwnerNodeId() {
        RequestAuthzContext ctx = CURRENT.get();
        return ctx == null ? null : ctx.ownerNodeId();
    }

    public static String currentOwnerNodePath() {
        RequestAuthzContext ctx = CURRENT.get();
        return ctx == null ? null : ctx.ownerNodePath();
    }

    /** Explicitly binds a captured {@link RequestAuthzContext} onto a worker thread. */
    public static Scope bindSnapshot(RequestAuthzContext snapshot) {
        RequestAuthzContext prev = CURRENT.get();
        if (snapshot == null) CURRENT.remove();
        else CURRENT.set(snapshot);
        return () -> {
            if (prev == null) CURRENT.remove();
            else CURRENT.set(prev);
        };
    }

    public static Scope bind(String userId, String tenantId, DataScopeContext dataScope, AppAuthzEnvelope appEnvelope) {
        return bind(userId, tenantId, dataScope, appEnvelope, null);
    }

    public static Scope bind(
            String userId,
            String tenantId,
            DataScopeContext dataScope,
            AppAuthzEnvelope appEnvelope,
            String callerChannel) {
        RequestAuthzContext prev = CURRENT.get();
        String normUser = trim(userId);
        String normTenant = trim(tenantId);
        String normChannel = trim(callerChannel);
        if (normUser.isEmpty() && dataScope != null) normUser = trim(dataScope.userId());
        if (normUser.isEmpty() && appEnvelope != null) normUser = trim(appEnvelope.userId());
        if (normTenant.isEmpty() && dataScope != null) normTenant = trim(dataScope.tenantId());
        if (normTenant.isEmpty() && appEnvelope != null) normTenant = trim(appEnvelope.tenantId());

        if (normUser.isEmpty() && normTenant.isEmpty() && dataScope == null && appEnvelope == null && normChannel.isEmpty()) {
            CURRENT.remove();
        } else {
            CURRENT.set(new RequestAuthzContext(
                    normUser.isEmpty() ? null : normUser,
                    normTenant.isEmpty() ? null : normTenant,
                    dataScope,
                    appEnvelope,
                    normChannel.isEmpty() ? null : normChannel));
        }
        return () -> {
            if (prev == null) CURRENT.remove();
            else CURRENT.set(prev);
        };
    }

    /** Updates only the active {@link DataScopeContext} on the current thread (used by interceptors). */
    public static void updateDataScope(DataScopeContext dataScope) {
        RequestAuthzContext cur = CURRENT.get();
        if (cur == null) {
            if (dataScope != null) {
                CURRENT.set(new RequestAuthzContext(dataScope.userId(), dataScope.tenantId(), dataScope, null, null));
            }
            return;
        }
        CURRENT.set(new RequestAuthzContext(
                cur.userId(), cur.tenantId(), dataScope, cur.appEnvelope(), cur.callerChannel()));
    }

    private static String trim(String v) {
        return v == null ? "" : v.trim();
    }
}
