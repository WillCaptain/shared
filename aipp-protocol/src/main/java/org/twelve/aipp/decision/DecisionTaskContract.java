package org.twelve.aipp.decision;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Shared protocol contract for stateful Decision Instances, parameter validation,
 * standard Decision Widgets, and Sting personal-wall {@code decision} todos.
 *
 * <p>Normative spec: {@code aipp-protocol/spec/decision-instance-widgets.md}.
 */
public final class DecisionTaskContract {

    // ── Capability tool names ──────────────────────────────────────────────────

    /** Host/Entitir tool invoked when a standard widget submits parameter values/verdict. */
    public static final String DECISION_WIDGET_SUBMIT_TOOL = "decision_widget_submit";
    /** Entitir tool to fetch live state & widget payload for a decision widget task. */
    public static final String DECISION_WIDGET_GET_TOOL = "decision_widget_get";
    /** Sting-One tool to dispatch/upsert personal-wall todo cards tagged {@code decision}. */
    public static final String STING_DECISION_TASK_DISPATCH_TOOL = "sting_decision_task_dispatch";
    /** Sting-One tool to sync status transitions (submitted/done/expired/rejected/cancelled). */
    public static final String STING_DECISION_TASK_SYNC_TOOL = "sting_decision_task_sync";

    /** Sting tag applied to all decision task todos. */
    public static final String STING_DECISION_TAG = "decision";

    // ── Validation verdicts (Outline parameter_validate return values) ─────────

    public enum ValidationVerdict {
        READY,
        PENDING,
        REJECTED;

        /**
         * Parses an Outline {@code parameter_validate} evaluation result.
         * Supports both tri-state strings ({@code "READY"}, {@code "PENDING"}, {@code "REJECTED"})
         * and legacy booleans ({@code true} -> {@link #READY}, {@code false} -> {@link #PENDING}).
         */
        public static ValidationVerdict parse(Object raw) {
            if (raw == null) return PENDING;
            if (raw instanceof Boolean b) return b ? READY : PENDING;
            if (raw instanceof ValidationVerdict v) return v;
            String s = String.valueOf(raw).trim().toUpperCase(Locale.ROOT);
            return switch (s) {
                case "READY", "TRUE", "PASS", "PASSED", "OK", "APPROVED" -> READY;
                case "REJECTED", "REJECT", "DENIED" -> REJECTED;
                case "PENDING", "FALSE", "WAITING", "" -> PENDING;
                default -> throw new IllegalArgumentException(
                        "Unsupported parameter_validate verdict: " + raw);
            };
        }
    }

    // ── Instance & task states ─────────────────────────────────────────────────

    public static final Set<String> INSTANCE_STATUSES = Set.of(
            "TRIGGERED", "WAITING_INPUT", "DECIDED", "EXECUTING",
            "EXECUTED", "REJECTED", "EXPIRED", "WITHDRAWN", "FAILED"
    );

    public static final Set<String> TERMINAL_INSTANCE_STATUSES = Set.of(
            "EXECUTED", "REJECTED", "EXPIRED", "WITHDRAWN"
    );

    public static final Set<String> TASK_STATUSES = Set.of(
            "OPEN", "SUBMITTED", "DONE", "EXPIRED", "REJECTED", "CANCELLED"
    );

    public static final Set<String> WIDGET_MODES = Set.of(
            "dynamic", "designed", "custom"
    );

    public static final Set<String> SUBMISSION_VERDICTS = Set.of(
            "submit", "approve", "reject"
    );

    public static final Set<String> VERDICT_MODES = Set.of(
            "submit_only", "approve_reject"
    );

    // ── Lifecycle event types pushed from Entitir to EAI-One ──────────────────

    public static final String EVENT_DECISION_LIFECYCLE = "DecisionLifecycleEvent";
    public static final Set<String> LIFECYCLE_STAGES = Set.of(
            "WAITING_INPUT", "SUBMITTED", "EXECUTED", "REJECTED", "EXPIRED", "WITHDRAWN", "FAILED"
    );

    private DecisionTaskContract() {}

    public static void assertValidWidgetTaskPayload(Map<String, ?> payload) {
        if (payload == null) throw new IllegalArgumentException("decision widget payload is required");
        requireNonBlank(payload, "world_id");
        requireNonBlank(payload, "instance_id");
        requireNonBlank(payload, "task_id");
        requireNonBlank(payload, "widget_id");
        String mode = text(payload.get("mode")).toLowerCase(Locale.ROOT);
        if (!WIDGET_MODES.contains(mode)) {
            throw new IllegalArgumentException("Invalid widget mode: " + mode);
        }
        String status = text(payload.get("status")).toUpperCase(Locale.ROOT);
        if (!TASK_STATUSES.contains(status)) {
            throw new IllegalArgumentException("Invalid task status: " + status);
        }
        Object schema = payload.get("schema");
        if (schema != null && !(schema instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("schema must be an object when present");
        }
    }

    public static void assertValidSubmission(Map<String, ?> submission) {
        if (submission == null) throw new IllegalArgumentException("submission is required");
        requireNonBlank(submission, "world_id");
        requireNonBlank(submission, "instance_id");
        requireNonBlank(submission, "task_id");
        String verdict = text(submission.get("verdict")).toLowerCase(Locale.ROOT);
        if (verdict.isBlank()) verdict = "submit";
        if (!SUBMISSION_VERDICTS.contains(verdict)) {
            throw new IllegalArgumentException("Invalid submission verdict: " + verdict);
        }
        Object values = submission.get("values");
        if (values != null && !(values instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("values must be an object");
        }
    }

    public static void assertValidDispatchArgs(Map<String, ?> args) {
        if (args == null) throw new IllegalArgumentException("dispatch args required");
        requireNonBlank(args, "world_id");
        requireNonBlank(args, "instance_id");
        requireNonBlank(args, "title");
        Object tasks = args.get("tasks");
        if (!(tasks instanceof Collection<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("tasks[] must be a non-empty list");
        }
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> row)) {
                throw new IllegalArgumentException("Each task must be an object");
            }
            requireNonBlank(row, "task_id");
            requireNonBlank(row, "widget_id");
            requireNonBlank(row, "assignee_user_id");
        }
    }

    private static void requireNonBlank(Map<?, ?> m, String key) {
        if (text(m.get(key)).isBlank()) {
            throw new IllegalArgumentException(key + " is required");
        }
    }

    private static String text(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
