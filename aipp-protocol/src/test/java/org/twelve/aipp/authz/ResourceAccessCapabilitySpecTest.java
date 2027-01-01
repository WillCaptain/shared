package org.twelve.aipp.authz;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResourceAccessCapabilitySpecTest {

    @Test
    @SuppressWarnings("unchecked")
    void buildsProviderNeutralHostEffect() {
        Map<String, Object> effect = ResourceAccessCapabilitySpec.effect(
                "authz-provider", "/runtime/resource-access-interface.js");

        assertThat(effect.get("type")).isEqualTo("shared.resource.access/v1");
        Map<String, Object> payload = (Map<String, Object>) effect.get("payload");
        assertThat(payload.get("schema_version")).isEqualTo(1);
        assertThat(payload.get("app_id")).isEqualTo("authz-provider");
        assertThat(payload.get("module_url")).isEqualTo("/runtime/resource-access-interface.js");
        assertThat((List<String>) payload.get("operations")).contains(
                "policy_grants_list", "grant_permission", "revoke_permission",
                "user_roles_list", "org_tree", "find_user");
    }

    @Test
    void rejectsBlankProviderMetadata() {
        assertThatThrownBy(() -> ResourceAccessCapabilitySpec.effect("", "/runtime/x.js"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ResourceAccessCapabilitySpec.effect("p", "  "))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
