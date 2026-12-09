package org.twelve.aipp.capability;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Shared canonical IM channel binding specification used by {@code user-one} (Extra Profile),
 * {@code builder-one} (IM connectors), {@code world-one} (Sender ∩ Recipient fan-out), and UI widgets.
 */
public final class UserChannelSpec {

    public static final String WECOM = "wecom";
    public static final String WECHAT = "wechat";
    public static final String FEISHU = "feishu";
    public static final String DINGTALK = "dingtalk";

    public static final List<String> ALL_CHANNELS = List.of(WECOM, WECHAT, FEISHU, DINGTALK);
    public static final Set<String> VALID_CHANNELS = Set.copyOf(ALL_CHANNELS);

    /** Channels with official server-side rich-card push APIs. */
    public static final Set<String> SERVER_PUSH_CHANNELS = Set.of(WECOM, FEISHU, DINGTALK);

    private UserChannelSpec() {}

    public static boolean isValidChannel(String channel) {
        return channel != null && VALID_CHANNELS.contains(channel.trim().toLowerCase(Locale.ROOT));
    }

    public static String normalizeChannelId(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (VALID_CHANNELS.contains(s)) return s;
        if (s.contains("wecom") || s.contains("wework") || s.contains("企业微信")) return WECOM;
        if (s.contains("wechat") || s.contains("weixin") || s.contains("微信")) return WECHAT;
        if (s.contains("feishu") || s.contains("lark") || s.contains("飞书")) return FEISHU;
        if (s.contains("dingtalk") || s.contains("dingding") || s.contains("钉钉")) return DINGTALK;
        return "";
    }

    public static Map<String, Object> channelCatalogEntry(String id) {
        return switch (id) {
            case WECOM -> Map.of("id", WECOM, "label_en", "WeCom", "label_zh", "企业微信", "server_push", true);
            case WECHAT -> Map.of("id", WECHAT, "label_en", "WeChat", "label_zh", "微信", "server_push", false);
            case FEISHU -> Map.of("id", FEISHU, "label_en", "Feishu", "label_zh", "飞书", "server_push", true);
            case DINGTALK -> Map.of("id", DINGTALK, "label_en", "DingTalk", "label_zh", "钉钉", "server_push", true);
            default -> Map.of("id", id, "label_en", id, "label_zh", id, "server_push", false);
        };
    }

    public static List<Map<String, Object>> catalog() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String id : ALL_CHANNELS) out.add(channelCatalogEntry(id));
        return out;
    }

    /**
     * Normalize a user's channel bindings map ({@code channelId -> { account_id, display_name, corp_id, enabled }}).
     */
    public static Map<String, Map<String, Object>> normalizeBindings(Map<?, ?> raw) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        if (raw == null) return out;
        for (String ch : ALL_CHANNELS) {
            Object val = raw.get(ch);
            if (!(val instanceof Map<?, ?> m)) continue;
            String accountId = truncate(str(m.get("account_id")), 160);
            String displayName = truncate(str(m.get("display_name")), 120);
            String corpId = truncate(str(m.get("corp_id")), 120);
            boolean enabled = !Boolean.FALSE.equals(m.get("enabled"))
                    && !"false".equalsIgnoreCase(str(m.get("enabled")));
            if (accountId.isBlank()) continue;
            LinkedHashMap<String, Object> entry = new LinkedHashMap<>();
            entry.put("channel", ch);
            entry.put("account_id", accountId);
            if (!displayName.isBlank()) entry.put("display_name", displayName);
            if (!corpId.isBlank()) entry.put("corp_id", corpId);
            entry.put("enabled", enabled);
            out.put(ch, entry);
        }
        return out;
    }

    /**
     * Compute {@code senderChannels ∩ recipientEnabledChannels} in canonical channel order.
     */
    public static List<String> intersectChannels(
            Collection<String> senderChannels,
            Map<String, Map<String, Object>> recipientBindings) {
        if (senderChannels == null || senderChannels.isEmpty()
                || recipientBindings == null || recipientBindings.isEmpty()) {
            return List.of();
        }
        Set<String> senderSet = new LinkedHashSet<>();
        for (String s : senderChannels) {
            String norm = normalizeChannelId(s);
            if (!norm.isBlank()) senderSet.add(norm);
        }
        List<String> out = new ArrayList<>();
        for (String ch : ALL_CHANNELS) {
            if (!senderSet.contains(ch)) continue;
            Map<String, Object> binding = recipientBindings.get(ch);
            if (binding == null) continue;
            if (Boolean.FALSE.equals(binding.get("enabled"))) continue;
            if (str(binding.get("account_id")).isBlank()) continue;
            out.add(ch);
        }
        return out;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}
