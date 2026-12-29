package org.twelve.aipp.decision;

import org.junit.jupiter.api.Test;
import org.twelve.aipp.AippSystemWidget;
import org.twelve.aipp.decision.DecisionTaskContract.ValidationVerdict;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DecisionTaskContractTest {

    @Test
    void parsesTriStateAndLegacyBooleanVerdicts() {
        assertThat(ValidationVerdict.parse("READY")).isEqualTo(ValidationVerdict.READY);
        assertThat(ValidationVerdict.parse("ready")).isEqualTo(ValidationVerdict.READY);
        assertThat(ValidationVerdict.parse(Boolean.TRUE)).isEqualTo(ValidationVerdict.READY);

        assertThat(ValidationVerdict.parse("PENDING")).isEqualTo(ValidationVerdict.PENDING);
        assertThat(ValidationVerdict.parse(Boolean.FALSE)).isEqualTo(ValidationVerdict.PENDING);
        assertThat(ValidationVerdict.parse(null)).isEqualTo(ValidationVerdict.PENDING);

        assertThat(ValidationVerdict.parse("REJECTED")).isEqualTo(ValidationVerdict.REJECTED);
        assertThat(ValidationVerdict.parse("reject")).isEqualTo(ValidationVerdict.REJECTED);

        assertThatThrownBy(() -> ValidationVerdict.parse("MAYBE"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validatesWidgetTaskAndSubmissionPayloads() {
        assertThat(AippSystemWidget.isSystemWidget(AippSystemWidget.DECISION_WIDGET)).isTrue();
        assertThat(AippSystemWidget.DECISION_WIDGET).isEqualTo("sys.decision-widget");

        Map<String, Object> payload = Map.of(
                "world_id", "world-finance",
                "instance_id", "di-1",
                "task_id", "dt-1",
                "widget_id", "mgr_review",
                "mode", "designed",
                "status", "OPEN",
                "schema", Map.of("fields", List.of())
        );
        assertThatCode(() -> DecisionTaskContract.assertValidWidgetTaskPayload(payload))
                .doesNotThrowAnyException();

        assertThatThrownBy(() -> DecisionTaskContract.assertValidWidgetTaskPayload(Map.of(
                "world_id", "w", "instance_id", "i", "task_id", "t",
                "widget_id", "w1", "mode", "anna", "status", "OPEN")))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatCode(() -> DecisionTaskContract.assertValidSubmission(Map.of(
                "world_id", "world-finance",
                "instance_id", "di-1",
                "task_id", "dt-1",
                "verdict", "approve",
                "values", Map.of("manager_verdict", "approve"))))
                .doesNotThrowAnyException();

        assertThatCode(() -> DecisionTaskContract.assertValidDispatchArgs(Map.of(
                "world_id", "world-finance",
                "instance_id", "di-1",
                "title", "Approve Expense #2026-088",
                "tasks", List.of(Map.of(
                        "task_id", "dt-1",
                        "widget_id", "mgr_review",
                        "assignee_user_id", "u-mgr-1")))))
                .doesNotThrowAnyException();
    }
}
