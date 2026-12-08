package org.twelve.aipp.capability;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Shared OS-style Capability Interface (Slot) and Universal Card contract used by both the Host
 * and independent AIPPs.
 */
public final class CapabilitySlotSpec {

    public static final String CARD_SCHEMA = "once.card/v1";

    public static final String SLOT_VOICE_MEETING = "cap.voice_meeting";
    public static final String SLOT_VIDEO_MEETING = "cap.video_meeting";
    public static final String SLOT_MAIL = "cap.mail";
    public static final String SLOT_CARD_INJECT = "cap.card.inject";
    public static final String SLOT_CARD_SHARE = "cap.card.share";
    public static final String SLOT_DOCUMENT = "cap.document";
    public static final String SLOT_SCHEDULE = "cap.schedule";
    public static final String SLOT_CONTACT = "cap.contact";

    public static final List<String> ALL_SLOTS = List.of(
            SLOT_VOICE_MEETING, SLOT_VIDEO_MEETING, SLOT_MAIL,
            SLOT_CARD_INJECT, SLOT_CARD_SHARE,
            SLOT_DOCUMENT, SLOT_SCHEDULE, SLOT_CONTACT);

    public static final Set<String> VALID_SLOTS = Set.copyOf(ALL_SLOTS);

    public static final List<String> CARD_KINDS = List.of(
            "document", "contact", "schedule", "mail", "work_item");

    public static final Set<String> VALID_CARD_KINDS = Set.copyOf(CARD_KINDS);

    private CapabilitySlotSpec() {}

    public static boolean isValidSlot(String slotId) {
        return slotId != null && !slotId.isBlank() && VALID_SLOTS.contains(slotId.trim().toLowerCase());
    }

    public static List<String> normalizeSlots(Object raw) {
        Set<String> out = new LinkedHashSet<>();
        for (String item : toStringItems(raw)) {
            String key = item.toLowerCase();
            if (VALID_SLOTS.contains(key)) {
                out.add(key);
            }
        }
        return List.copyOf(out);
    }

    public static List<String> normalizeCardKinds(Object raw) {
        Set<String> out = new LinkedHashSet<>();
        for (String item : toStringItems(raw)) {
            String key = item.toLowerCase();
            if (VALID_CARD_KINDS.contains(key)) {
                out.add(key);
            }
        }
        return List.copyOf(out);
    }

    private static List<String> toStringItems(Object raw) {
        List<String> out = new ArrayList<>();
        if (raw instanceof Collection<?> col) {
            for (Object item : col) {
                if (item != null) {
                    String s = String.valueOf(item).trim();
                    if (!s.isBlank()) out.add(s);
                }
            }
        } else if (raw instanceof String s && !s.isBlank()) {
            for (String part : s.split("[,;\\s]+")) {
                String p = part.trim();
                if (!p.isBlank()) out.add(p);
            }
        }
        return out;
    }
}
