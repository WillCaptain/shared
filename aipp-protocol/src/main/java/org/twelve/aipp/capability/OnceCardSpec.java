package org.twelve.aipp.capability;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Shared Universal Share Card envelope ({@code once.card/v1}) used across Email, Sting, Anna,
 * Note-One, Together ({@code chat-one}), and external IM fan-out ({@code builder-one}).
 */
public final class OnceCardSpec {

    public static final String SCHEMA = CapabilitySlotSpec.CARD_SCHEMA;
    public static final String WIDGET_TYPE = "once-card";
    public static final String CHAT_MESSAGE_KIND = "once_card";

    public static final Set<String> VALID_KINDS = Set.of(
            "mail", "anna", "document", "schedule", "work_item", "contact",
            "chat_bundle", "file", "knowledge", "link", "notice", "my_app");

    private static final int MAX_TITLE = 240;
    private static final int MAX_SUBTITLE = 300;
    private static final int MAX_SUMMARY = 1200;
    private static final int MAX_BODY_PREVIEW = 12_000;
    private static final int MAX_META_ROWS = 12;
    private static final int MAX_ATTACHMENTS = 16;

    private OnceCardSpec() {}

    /**
     * Validate and normalize an incoming {@code once.card/v1} payload into a clean, bounded map.
     *
     * @throws IllegalArgumentException if required fields ({@code title}) are missing
     */
    public static Map<String, Object> normalize(Map<?, ?> raw) {
        if (raw == null || raw.isEmpty()) {
            throw new IllegalArgumentException("card payload is required");
        }
        String schema = str(raw.get("schema"));
        if (!schema.isBlank() && !SCHEMA.equals(schema)) {
            throw new IllegalArgumentException("unsupported card schema: " + schema);
        }
        String title = truncate(str(raw.get("title")), MAX_TITLE);
        if (title.isBlank()) {
            throw new IllegalArgumentException("card title is required");
        }
        String kind = str(raw.get("kind")).toLowerCase(Locale.ROOT);
        if (!VALID_KINDS.contains(kind)) {
            kind = "notice";
        }
        String id = truncate(str(raw.get("id")), 180);
        String subtitle = truncate(str(raw.get("subtitle")), MAX_SUBTITLE);
        String summary = truncate(str(raw.get("summary")), MAX_SUMMARY);
        String bodyPreview = truncate(str(raw.get("body_preview")), MAX_BODY_PREVIEW);
        String accent = normalizeAccent(str(raw.get("accent")));

        LinkedHashMap<String, Object> card = new LinkedHashMap<>();
        card.put("schema", SCHEMA);
        card.put("kind", kind);
        if (!id.isBlank()) card.put("id", id);
        card.put("title", title);
        if (!subtitle.isBlank()) card.put("subtitle", subtitle);
        if (!summary.isBlank()) card.put("summary", summary);
        if (!bodyPreview.isBlank()) card.put("body_preview", bodyPreview);
        card.put("accent", accent);

        if (raw.get("source") instanceof Map<?, ?> srcMap) {
            LinkedHashMap<String, Object> src = new LinkedHashMap<>();
            putIfNonBlank(src, "provider", truncate(str(srcMap.get("provider")), 60));
            putIfNonBlank(src, "provider_id", truncate(str(srcMap.get("provider_id")), 120));
            putIfNonBlank(src, "provider_name", truncate(str(srcMap.get("provider_name")), 120));
            putIfNonBlank(src, "account_email", truncate(str(srcMap.get("account_email")), 180));
            putIfNonBlank(src, "external_id", truncate(str(srcMap.get("external_id")), 180));
            putIfNonBlank(src, "url", truncate(str(srcMap.get("url")), 1000));
            if (!src.isEmpty()) card.put("source", src);
        }

        if (raw.get("meta") instanceof List<?> metaList) {
            List<Map<String, String>> meta = new ArrayList<>();
            for (Object item : metaList) {
                if (meta.size() >= MAX_META_ROWS) break;
                if (item instanceof Map<?, ?> m) {
                    String label = truncate(str(m.get("label")), 60);
                    String value = truncate(str(m.get("value")), 300);
                    if (!label.isBlank() && !value.isBlank()) {
                        meta.add(Map.of("label", label, "value", value));
                    }
                }
            }
            if (!meta.isEmpty()) card.put("meta", meta);
        }

        if (raw.get("attachments") instanceof List<?> attList) {
            List<Map<String, Object>> atts = new ArrayList<>();
            for (Object item : attList) {
                if (atts.size() >= MAX_ATTACHMENTS) break;
                if (item instanceof Map<?, ?> m) {
                    String filename = truncate(str(m.get("filename")), 200);
                    if (!filename.isBlank()) {
                        LinkedHashMap<String, Object> a = new LinkedHashMap<>();
                        a.put("filename", filename);
                        if (m.get("size") instanceof Number n) a.put("size", Math.max(0L, n.longValue()));
                        putIfNonBlank(a, "content_type", truncate(str(m.get("content_type")), 120));
                        atts.add(a);
                    }
                }
            }
            if (!atts.isEmpty()) card.put("attachments", atts);
        }

        if (raw.get("actions") instanceof List<?> actList) {
            List<Map<String, Object>> actions = new ArrayList<>();
            for (Object item : actList) {
                if (actions.size() >= 6) break;
                if (item instanceof Map<?, ?> m) {
                    String aid = truncate(str(m.get("id")), 60);
                    String label = truncate(str(m.get("label")), 80);
                    String akind = truncate(str(m.get("kind")), 40);
                    String url = truncate(str(m.get("url")), 1000);
                    String tool = truncate(str(m.get("tool")), 80);
                    if (!label.isBlank()) {
                        LinkedHashMap<String, Object> a = new LinkedHashMap<>();
                        if (!aid.isBlank()) a.put("id", aid);
                        a.put("label", label);
                        if (!akind.isBlank()) a.put("kind", akind);
                        if (!url.isBlank()) a.put("url", url);
                        if (!tool.isBlank()) a.put("tool", tool);
                        if (m.get("args") instanceof Map<?, ?> rawArgs && !rawArgs.isEmpty()) {
                            LinkedHashMap<String, Object> safeArgs = new LinkedHashMap<>();
                            int count = 0;
                            for (Map.Entry<?, ?> e : rawArgs.entrySet()) {
                                if (count >= 16) break;
                                String k = truncate(str(e.getKey()), 60);
                                Object v = e.getValue();
                                if (k.isBlank() || v == null) continue;
                                if (v instanceof String sv) safeArgs.put(k, truncate(sv, 500));
                                else if (v instanceof Number || v instanceof Boolean) safeArgs.put(k, v);
                                count++;
                            }
                            if (!safeArgs.isEmpty()) a.put("args", safeArgs);
                        }
                        actions.add(a);
                    }
                }
            }
            if (!actions.isEmpty()) card.put("actions", actions);
        }

        if (raw.get("delivery_channels") instanceof List<?> dcList) {
            List<String> channels = new ArrayList<>();
            for (Object item : dcList) {
                String c = str(item).toLowerCase(Locale.ROOT);
                if (!c.isBlank() && !channels.contains(c)) channels.add(c);
            }
            if (!channels.isEmpty()) card.put("delivery_channels", channels);
        }

        if (raw.get("fields") instanceof Map<?, ?> fieldsMap && !fieldsMap.isEmpty()) {
            card.put("fields", fieldsMap);
        }

        return card;
    }

    /** Wrap a normalized card in Together's standard collaboration payload envelope. */
    public static Map<String, Object> wrapForTogether(Map<String, Object> normalizedCard) {
        LinkedHashMap<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("widget_type", WIDGET_TYPE);
        envelope.put("data", normalizedCard);
        return envelope;
    }

    private static String normalizeAccent(String raw) {
        String s = raw.toLowerCase(Locale.ROOT);
        return switch (s) {
            case "success", "warning", "danger", "neutral", "accent", "info" -> s;
            default -> "accent";
        };
    }

    private static void putIfNonBlank(Map<String, Object> m, String key, String value) {
        if (value != null && !value.isBlank()) m.put(key, value);
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}
