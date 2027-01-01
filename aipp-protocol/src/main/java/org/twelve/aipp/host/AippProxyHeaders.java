package org.twelve.aipp.host;

/** Trusted headers added by a Host while proxying authenticated browser traffic to an AIPP. */
public final class AippProxyHeaders {

    public static final String USER_ID = "X-Ones-User-Id";
    public static final String ORG_ID = "X-Ones-Org-Id";
    /** Base64URL-encoded JSON of {@code shared.data-scope-context/v1} injected by Host. */
    public static final String AUTHZ_CONTEXT = "X-Ones-Authz-Context";
    /** Base64URL-encoded JSON of {@code shared.app-authz-envelope/v1} injected by Host for app-level function checks. */
    public static final String APP_AUTHZ = "X-Ones-App-Authz";
    /** Caller invocation channel ({@code human_ui}, {@code interactive_agent}, {@code autonomous_agent}). */
    public static final String CALLER_CHANNEL = "X-Ones-Caller-Channel";
    /** Standard AIPP discovery endpoint exposing {@code @RequireFunctionAuthority} descriptors. */
    public static final String AUTHORITY_FUNCTIONS_PATH = "/api/authority/functions";

    private AippProxyHeaders() {}
}
