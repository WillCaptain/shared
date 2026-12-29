package org.twelve.aipp.userprofile;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrgAssigneeCapabilitySpecTest {

    @Test
    void buildsValidResolveRequestAndChecksResponse() {
        Map<String, Object> req = OrgAssigneeCapabilitySpec.resolveRequest(
                "12th",
                List.of("u-1"),
                List.of("dept_manager"),
                "dept-eng",
                OrgAssigneeCapabilitySpec.RELATION_DIRECT_MANAGER,
                "u-emp-1");
        assertThat(req).containsEntry("org_id", "12th")
                .containsEntry("department_id", "dept-eng")
                .containsEntry("relation", "direct_manager");

        assertThatThrownBy(() -> OrgAssigneeCapabilitySpec.resolveRequest(
                "12th", List.of(), List.of(), null, "cousin", "u-1"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatCode(() -> OrgAssigneeCapabilitySpec.assertValidResolveResponse(Map.of(
                "ok", true,
                "assignees", List.of(Map.of("user_id", "u-mgr-1", "display_name", "Alice")))))
                .doesNotThrowAnyException();

        assertThatThrownBy(() -> OrgAssigneeCapabilitySpec.assertValidResolveResponse(Map.of(
                "ok", true,
                "assignees", List.of(Map.of("display_name", "MissingId")))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
