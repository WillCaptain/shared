package org.twelve.aipp.identity;

/**
 * Provider-neutral identity capability contract.
 *
 * <p>This type intentionally contains names only. Providers implement the capability and Hosts
 * implement transport, validation, and policy outside the shared protocol module.
 */
public interface AippIdentityContract {
    String GET_USER_TOOL_NAME = "get_user";
    String ACCOUNT_TOOL_NAME = "user_account";
    String ACCOUNT_UI_PROVIDER_PATH = "/api/identity/account-ui.js";
    String EXTRA_PROFILE_PATH = "/api/identity/extra-profile";
    String EXTRA_PROFILE_RESOLVE_PATH = "/api/identity/extra-profile/resolve";
    String CHANNELS_RESOLVE_PATH = "/api/identity/channels/resolve";
    String EVIDENCE_DELEGATIONS_PATH = "/api/evidence/delegations";
    String SECURITY_PATH_PREFIX = "/api/security/";
    String OK_FIELD = "ok";
    String USER_FIELD = "user";
    String USER_ID_FIELD = "id";
    String USER_NAME_FIELD = "name";
}
