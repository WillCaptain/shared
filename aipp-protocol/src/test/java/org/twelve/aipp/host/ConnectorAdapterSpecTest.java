package org.twelve.aipp.host;

import org.junit.jupiter.api.Test;
import org.twelve.aipp.capability.CapabilitySlotSpec;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConnectorAdapterSpecTest {

    @Test
    @SuppressWarnings("unchecked")
    void normalizesExecPackAdapterAndAutoResolvesSetupSkill() {
        Map<String, Object> raw = Map.of(
                "id", "facebook",
                "name", "Facebook",
                "category", "social",
                "protocol", "exec",
                "runtime", "node",
                "icon_svg", "<svg viewBox='0 0 24 24'><circle cx='12' cy='12' r='10'/></svg>",
                "fields", List.of(
                        Map.of("key", "FB_PAGE_ID", "label", "Page ID", "type", "text", "required", true),
                        Map.of("key", "FB_PAGE_TOKEN", "label", "Page Token", "type", "secret", "required", true)),
                "fulfills", List.of(CapabilitySlotSpec.SLOT_CARD_SHARE, "invalid.slot"));

        Map<String, Object> normalized = ConnectorAdapterSpec.normalizePackAdapter(
                raw,
                "facebook-connector",
                "1.0.0",
                "Facebook Connector",
                "Post & share via Facebook Graph API",
                List.of(Map.of("id", "connector_facebook", "path", "skills/connector_facebook/SKILL.md")));

        assertThat(normalized.get("preset_id")).isEqualTo("facebook");
        assertThat(normalized.get("adapter_id")).isEqualTo("facebook");
        assertThat(normalized.get("protocol")).isEqualTo("exec");
        assertThat(normalized.get("transport")).isEqualTo("exec");
        assertThat(normalized.get("source")).isEqualTo("plugin");
        assertThat(normalized.get("setup_skill")).isEqualTo("connector_facebook");
        assertThat(normalized.get("runtime")).isEqualTo("node");
        assertThat(normalized.get("entry")).isEqualTo("server.js");
        assertThat(normalized.get("verify")).isEqualTo("/verify");
        assertThat(normalized.get("invoke")).isEqualTo("/invoke");
        assertThat((List<String>) normalized.get("fulfills")).containsExactly(CapabilitySlotSpec.SLOT_CARD_SHARE);
        assertThat((List<Map<String, Object>>) normalized.get("fields")).hasSize(2);
        assertThat((List<Map<String, Object>>) normalized.get("env_fields")).hasSize(2);
        assertThat(String.valueOf(normalized.get("icon_svg"))).startsWith("<svg");
    }

    @Test
    void rejectsUnsafeSvgAndPathTraversalEntry() {
        assertThat(ConnectorAdapterSpec.sanitizeInlineSvg("<svg onload='alert(1)'></svg>")).isEmpty();
        assertThat(ConnectorAdapterSpec.sanitizeInlineSvg("<svg><script>alert(1)</script></svg>")).isEmpty();

        assertThatThrownBy(() -> ConnectorAdapterSpec.normalizePackAdapter(
                Map.of("id", "bad", "protocol", "exec", "entry", "../evil.js"),
                "bad", "1.0.0", "Bad", "", List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("relative");
    }
}
