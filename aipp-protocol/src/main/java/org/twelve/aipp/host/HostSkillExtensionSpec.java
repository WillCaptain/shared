package org.twelve.aipp.host;

/**
 * Shared server-to-server contract between the Host and any independent AIPP that implements the
 * skill / custom-tool / MCP-connector extension interface ({@value #INTERFACE_ID}).
 *
 * <p>Callers (Host inference, ToolCatalog, CapabilitySlotService) talk only to this shared
 * interface and never hardcode which AIPP provides the implementation.
 */
public final class HostSkillExtensionSpec {

    public static final String CONTRACT_VERSION = "v1";
    public static final String INTERFACE_ID = "shared.skill-extension/v1";
    public static final String SKILLS_SURFACE = "skills";

    // ── Provider endpoints implemented by the AIPP providing INTERFACE_ID ────────────────────
    public static final String PROVIDER_PREFIX = "/api/extensions";
    public static final String PROVIDER_MCP_PRESETS = PROVIDER_PREFIX + "/mcp/presets";
    public static final String PROVIDER_MCP_CONNECTORS = PROVIDER_PREFIX + "/mcp/connectors";
    public static final String PROVIDER_MCP_TOOLS = PROVIDER_PREFIX + "/mcp/tools";
    public static final String PROVIDER_MCP_INVOKE = PROVIDER_PREFIX + "/mcp/invoke";
    public static final String PROVIDER_MCP_DEFAULT = PROVIDER_PREFIX + "/mcp/default";
    public static final String PROVIDER_CUSTOM_TOOLS = PROVIDER_PREFIX + "/custom-tools";
    public static final String PROVIDER_CUSTOM_TOOL_DEFS = PROVIDER_PREFIX + "/custom-tools/defs";
    public static final String PROVIDER_CUSTOM_TOOL_PAYLOAD = PROVIDER_PREFIX + "/custom-tools/payload";
    public static final String PROVIDER_CUSTOM_TOOL_INVOKE = PROVIDER_PREFIX + "/custom-tools/invoke";
    public static final String PROVIDER_LIBRARY_LIST = PROVIDER_PREFIX + "/library";
    public static final String PROVIDER_LIBRARY_SAVE = PROVIDER_PREFIX + "/library/save";
    public static final String PROVIDER_IM_CHANNELS = PROVIDER_PREFIX + "/im/channels";
    public static final String PROVIDER_IM_SEND_CARD = PROVIDER_PREFIX + "/im/send-card";

    // ── Host integration endpoints called by any authorized extension AIPP ───────────────────
    public static final String HOST_INTEGRATIONS_PREFIX = "/api/host/integrations/extensions";
    public static final String HOST_CATALOG_RELOAD = HOST_INTEGRATIONS_PREFIX + "/reload-catalog";
    public static final String HOST_CAPABILITY_SLOTS = HOST_INTEGRATIONS_PREFIX + "/capability-slots";
    public static final String HOST_CAPABILITY_TREES = HOST_INTEGRATIONS_PREFIX + "/capability-trees";
    public static final String HOST_EXTENSION_PACKS = HOST_INTEGRATIONS_PREFIX + "/packs";
    public static final String HOST_USER_EXTRA_PROFILE = HOST_INTEGRATIONS_PREFIX + "/user-extra-profile";
    public static final String HOST_OVERLAY_PREFIX = HOST_INTEGRATIONS_PREFIX + "/overlay/";

    private HostSkillExtensionSpec() {}
}
