package org.twelve.aipp.authz;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Provider-neutral wire contract for synchronizing SaaS tenant plan entitlements and seat limits.
 *
 * <p>Lives in {@code shared/aipp-protocol} so commercial services such as {@code billing-one}
 * remain decoupled from any specific identity provider implementation.
 */
public final class TenantEntitlementSyncContract {

    public static final String HEADER_SERVICE_TOKEN = "X-Service-Token";
    public static final String ENTITLEMENTS_PATH_PREFIX = "/api/internal/orgs/";
    public static final String ENTITLEMENTS_PATH_SUFFIX = "/entitlements";

    private TenantEntitlementSyncContract() {}

    public static String entitlementsPath(String orgId) {
        if (orgId == null || orgId.isBlank()) {
            throw new IllegalArgumentException("orgId is required");
        }
        return ENTITLEMENTS_PATH_PREFIX
                + URLEncoder.encode(orgId.trim(), StandardCharsets.UTF_8)
                + ENTITLEMENTS_PATH_SUFFIX;
    }

    public record AppEntitlementGrant(
            @JsonProperty("app_id") String appId,
            @JsonProperty("enabled") boolean enabled,
            @JsonProperty("source") String source,
            @JsonProperty("expires_at") Long expiresAtEpochMs) {}

    public record EntitlementSyncPayload(
            @JsonProperty("plan_code") String planCode,
            @JsonProperty("seat_limit") Integer seatLimit,
            @JsonProperty("apps") List<AppEntitlementGrant> apps,
            @JsonProperty("event_id") String eventId,
            @JsonProperty("sync_version") Long syncVersion) {

        public EntitlementSyncPayload(String planCode, Integer seatLimit, List<AppEntitlementGrant> apps) {
            this(planCode, seatLimit, apps, null, null);
        }
    }
}
