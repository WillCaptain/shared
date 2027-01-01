package org.twelve.aipp.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AippIdentityContractTest {
    @Test
    void remainsAProviderNeutralInterfaceWithoutImplementationMethods() {
        assertThat(AippIdentityContract.class.isInterface()).isTrue();
        assertThat(AippIdentityContract.class.getDeclaredMethods()).isEmpty();
        assertThat(AippIdentityContract.GET_USER_TOOL_NAME).isEqualTo("get_user");
        assertThat(AippIdentityContract.ACCOUNT_UI_PROVIDER_PATH)
                .isEqualTo("/api/identity/account-ui.js");
        assertThat(AippIdentityContract.EXTRA_PROFILE_PATH)
                .isEqualTo("/api/identity/extra-profile");
        assertThat(AippIdentityContract.EXTRA_PROFILE_RESOLVE_PATH)
                .isEqualTo("/api/identity/extra-profile/resolve");
        assertThat(AippIdentityContract.CHANNELS_RESOLVE_PATH)
                .isEqualTo("/api/identity/channels/resolve");
        assertThat(AippIdentityContract.EVIDENCE_DELEGATIONS_PATH)
                .isEqualTo("/api/evidence/delegations");
        assertThat(AippIdentityContract.SECURITY_PATH_PREFIX)
                .isEqualTo("/api/security/");
        assertThat(org.twelve.aipp.AippSystemWidget.CAPABILITY_TREE)
                .isEqualTo("sys.capability-tree");
        assertThat(org.twelve.aipp.AippSystemWidget.ONES_SETTINGS_PERSONAL)
                .isEqualTo("sys.ones-settings.personal");
        assertThat(org.twelve.aipp.AippSystemWidget.ONES_SETTINGS_GLOBAL)
                .isEqualTo("sys.ones-settings.global");
        assertThat(AippIdentityContract.class.getName()).doesNotContain("userone", "UserOne");
    }
}
