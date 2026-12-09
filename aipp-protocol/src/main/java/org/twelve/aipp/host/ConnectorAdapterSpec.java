package org.twelve.aipp.host;

import org.twelve.aipp.capability.CapabilitySlotSpec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shared contract for {@code ConnectorAdapter} descriptors — used by both built-in adapters
 * inside a connector-capable AIPP (such as {@code builder-one}) and external AIPP Extension Packs
 * shipping a {@code connector/adapter.json} surface ({@code spec/aipp-extension-packs.md}).
 *
 * <p>Deliberately minimal: every connector adapter declares one descriptor ({@code adapter.json})
 * and supports only two runtime operations ({@code verify} and {@code invoke}). There are only
 * three adapter protocols: {@link #PROTOCOL_MCP}, {@link #PROTOCOL_BUILTIN}, and
 * {@link #PROTOCOL_EXEC}.
 */
public final class ConnectorAdapterSpec {

    public static final String CONTRACT_VERSION = "v1";

    /** Adapter protocol kinds. */
    public static final String PROTOCOL_MCP = "mcp";
    public static final String PROTOCOL_BUILTIN = "builtin";
    public static final String PROTOCOL_EXEC = "exec";
    public static final Set<String> VALID_PROTOCOLS = Set.of(PROTOCOL_MCP, PROTOCOL_BUILTIN, PROTOCOL_EXEC);

    /** Connector transport values persisted on user connector rows. */
    public static final String TRANSPORT_HTTP = "http";
    public static final String TRANSPORT_SSE = "sse";
    public static final String TRANSPORT_STDIO = "stdio";
    public static final String TRANSPORT_IM = "im";
    public static final String TRANSPORT_IMAP = "imap";
    public static final String TRANSPORT_EXEC = "exec";
    public static final Set<String> VALID_TRANSPORTS = Set.of(
            TRANSPORT_HTTP, TRANSPORT_SSE, TRANSPORT_STDIO,
            TRANSPORT_IM, TRANSPORT_IMAP, TRANSPORT_EXEC);

    /** Pack layout & loopback HTTP endpoints for {@link #PROTOCOL_EXEC} adapters. */
    public static final String PACK_CONNECTOR_DIR = "connector";
    public static final String PACK_ADAPTER_JSON = "adapter.json";
    public static final String RUNTIME_NODE = "node";
    public static final String RUNTIME_JAR = "jar";
    public static final String DEFAULT_HEALTH_PATH = "/health";
    public static final String DEFAULT_VERIFY_PATH = "/verify";
    public static final String DEFAULT_INVOKE_PATH = "/invoke";

    private static final Pattern ADAPTER_ID_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9._-]{0,63}$");

    private ConnectorAdapterSpec() {}

    /**
     * Validate and normalize a raw {@code connector/adapter.json} descriptor from an AIPP
     * Extension Pack into the canonical connector preset/adapter descriptor shape consumed by
     * {@code builder-one} and its UI widget.
     */
    public static Map<String, Object> normalizePackAdapter(
            Map<String, Object> raw,
            String packId,
            String packVersion,
            String packTitle,
            String packDescription,
            List<Map<String, Object>> packSkills) {
        if (raw == null || raw.isEmpty()) {
            throw new IllegalArgumentException("connector/adapter.json must be a non-empty JSON object");
        }
        String id = sanitizeAdapterId(firstNonBlank(str(raw.get("id")), str(raw.get("adapter_id")), packId));
        if (id.isBlank() || !ADAPTER_ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("connector/adapter.json invalid id: " + id);
        }
        String name = firstNonBlank(str(raw.get("name")), str(raw.get("title")), packTitle, id);
        String protocol = firstNonBlank(str(raw.get("protocol")).toLowerCase(), PROTOCOL_MCP);
        if (!PROTOCOL_MCP.equals(protocol) && !PROTOCOL_EXEC.equals(protocol)) {
            throw new IllegalArgumentException(
                    "connector/adapter.json protocol must be 'mcp' or 'exec' (got: " + protocol + ")");
        }

        String transport = str(raw.get("transport")).toLowerCase();
        if (PROTOCOL_EXEC.equals(protocol)) {
            transport = TRANSPORT_EXEC;
        } else if (transport.isBlank() || !Set.of(TRANSPORT_HTTP, TRANSPORT_SSE, TRANSPORT_STDIO).contains(transport)) {
            transport = TRANSPORT_HTTP;
        }

        String category = firstNonBlank(str(raw.get("category")).toLowerCase(), "custom");
        String description = firstNonBlank(str(raw.get("description")), packDescription);
        String iconSvg = sanitizeInlineSvg(firstNonBlank(str(raw.get("icon_svg")), str(raw.get("icon"))));
        String setupSkill = firstNonBlank(str(raw.get("setup_skill")), str(raw.get("setup_skill_id")), firstSkillId(packSkills));

        List<Map<String, Object>> fields = normalizeFields(
                raw.get("fields") != null ? raw.get("fields") : raw.get("env_fields"));
        List<String> fulfills = CapabilitySlotSpec.normalizeSlots(raw.get("fulfills"));
        List<String> cardKinds = CapabilitySlotSpec.normalizeCardKinds(raw.get("card_kinds"));
        List<String> setupSteps = toStringList(raw.get("setup_steps"));

        LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        out.put("preset_id", id);
        out.put("adapter_id", id);
        out.put("name", name);
        out.put("category", category);
        out.put("description", description);
        out.put("protocol", protocol);
        out.put("transport", transport);
        out.put("source", "plugin");
        if (packId != null && !packId.isBlank()) out.put("pack_id", packId.trim());
        if (packVersion != null && !packVersion.isBlank()) out.put("pack_version", packVersion.trim());
        if (!iconSvg.isBlank()) out.put("icon_svg", iconSvg);
        if (!setupSkill.isBlank()) out.put("setup_skill", setupSkill);

        String defaultUrl = str(raw.get("default_url"));
        if (!defaultUrl.isBlank()) out.put("default_url", defaultUrl);
        String defaultCommand = str(raw.get("default_command"));
        if (!defaultCommand.isBlank()) out.put("default_command", defaultCommand);
        List<String> defaultArgs = toStringList(raw.get("default_args"));
        if (!defaultArgs.isEmpty()) out.put("default_args", defaultArgs);

        String authType = firstNonBlank(str(raw.get("auth_type")).toLowerCase(),
                PROTOCOL_EXEC.equals(protocol) ? "none" : "bearer");
        out.put("auth_type", authType);
        out.put("oauth_supported", false);
        out.put("oauth_configured", false);
        if (!str(raw.get("auth_label")).isBlank()) out.put("auth_label", str(raw.get("auth_label")));
        if (!str(raw.get("auth_placeholder")).isBlank()) out.put("auth_placeholder", str(raw.get("auth_placeholder")));
        if (!str(raw.get("token_help_url")).isBlank()) out.put("token_help_url", str(raw.get("token_help_url")));
        if (!str(raw.get("token_help_label")).isBlank()) out.put("token_help_label", str(raw.get("token_help_label")));
        if (!setupSteps.isEmpty()) out.put("setup_steps", setupSteps);
        if (!fields.isEmpty()) {
            out.put("fields", fields);
            out.put("env_fields", fields);
        }
        out.put("fulfills", fulfills);
        out.put("card_kinds", cardKinds);
        out.put("multi_instance", Boolean.TRUE.equals(raw.get("multi_instance")));
        if (!str(raw.get("note")).isBlank()) out.put("note", str(raw.get("note")));

        if (PROTOCOL_EXEC.equals(protocol)) {
            String runtime = firstNonBlank(str(raw.get("runtime")).toLowerCase(), RUNTIME_NODE);
            if (!RUNTIME_NODE.equals(runtime) && !RUNTIME_JAR.equals(runtime)) {
                throw new IllegalArgumentException(
                        "connector/adapter.json exec runtime must be 'node' or 'jar' (got: " + runtime + ")");
            }
            String entry = firstNonBlank(
                    str(raw.get("entry")),
                    str(raw.get("artifact")),
                    RUNTIME_JAR.equals(runtime) ? "server.jar" : "server.js");
            if (entry.contains("..") || entry.startsWith("/") || entry.startsWith("\\")) {
                throw new IllegalArgumentException("connector/adapter.json entry must be relative: " + entry);
            }
            out.put("runtime", runtime);
            out.put("entry", entry);
            out.put("health", firstNonBlank(str(raw.get("health")), DEFAULT_HEALTH_PATH));
            out.put("verify", firstNonBlank(str(raw.get("verify")), DEFAULT_VERIFY_PATH));
            out.put("invoke", firstNonBlank(str(raw.get("invoke")), DEFAULT_INVOKE_PATH));
        }

        return out;
    }

    /** Basic inline SVG safety check: allows only clean {@code <svg>...</svg>} with no scripts/event handlers. */
    public static String sanitizeInlineSvg(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isBlank()) return "";
        String lower = s.toLowerCase();
        if (!lower.startsWith("<svg") || !lower.endsWith("</svg>")) return "";
        if (lower.contains("<script") || lower.contains("javascript:") || lower.contains("onload=")
                || lower.contains("onerror=") || lower.contains("onclick=") || lower.contains("<foreignobject")) {
            return "";
        }
        return s;
    }

    public static List<Map<String, Object>> normalizeFields(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> m)) continue;
            String key = str(m.get("key"));
            if (key.isBlank()) continue;
            LinkedHashMap<String, Object> f = new LinkedHashMap<>();
            f.put("key", key);
            f.put("label", firstNonBlank(str(m.get("label")), key));
            String type = str(m.get("type")).toLowerCase();
            boolean secret = Boolean.TRUE.equals(m.get("secret")) || "secret".equals(type) || "password".equals(type);
            f.put("type", secret ? "secret" : "text");
            f.put("secret", secret);
            f.put("required", Boolean.TRUE.equals(m.get("required")));
            String ph = str(m.get("placeholder"));
            if (!ph.isBlank()) f.put("placeholder", ph);
            out.add(f);
        }
        return List.copyOf(out);
    }

    public static String sanitizeAdapterId(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase().replaceAll("[^a-z0-9._-]+", "_");
        while (s.startsWith("_") || s.startsWith("-")) s = s.substring(1);
        while (s.endsWith("_") || s.endsWith("-")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static String firstSkillId(List<Map<String, Object>> skills) {
        if (skills == null) return "";
        for (Map<String, Object> row : skills) {
            if (row == null) continue;
            String id = str(row.get("id"));
            if (!id.isBlank()) return id;
        }
        return "";
    }

    private static List<String> toStringList(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        List<String> out = new ArrayList<>();
        for (Object o : list) {
            String s = str(o);
            if (!s.isBlank()) out.add(s);
        }
        return List.copyOf(out);
    }

    private static String firstNonBlank(String... values) {
        if (values == null) return "";
        for (String v : values) {
            if (v != null && !v.isBlank()) return v.trim();
        }
        return "";
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }
}
