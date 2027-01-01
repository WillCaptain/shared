package org.twelve.aipp.authz;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares a SaaS function authority control point on an AIPP controller endpoint or method.
 *
 * <p>A single annotation acts as the source of truth for both:
 * <ol>
 *   <li>Startup catalog export ({@code GET /api/authority/functions}) so the Host automatically
 *       registers the function point into the identity authority without the AIPP depending on it.</li>
 *   <li>Runtime enforcement via {@code aipp-protocol-spring}'s {@code HandlerInterceptor}, which
 *       evaluates the Host-injected {@link AppAuthzEnvelope} in-memory and binds the resolved
 *       {@link DataScopeContext} into {@link AuthzContextHolder}.</li>
 * </ol>
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface RequireFunctionAuthority {

    /**
     * Function name or canonical {@code appId::name} identifier.
     * When bare (no {@code ::}), the AIPP's configured {@code appId} is prepended automatically.
     */
    String id();

    /** Optional explicit owning {@code app_id}; defaults to {@code aipp.host.app-id}. */
    String appId() default "";

    /** Function kind: {@code tool} or {@code action} (native REST endpoint). */
    String kind() default "action";

    /** Optional human-readable title shown in admin policy UIs. */
    String title() default "";

    /** Optional SaaS capability group key (e.g. {@code note.write}, {@code memory.write}). */
    String group() default "";

    /** Risk classification: {@code read}, {@code write}, {@code destructive}, or {@code admin}. */
    String risk() default "read";

    /** When {@code true}, requires an explicit grant even under {@code default_tool_policy=open}. */
    boolean requiresAuthority() default false;

    /** When {@code true}, holding a grant for this function gates visibility of the whole app. */
    boolean gatesApp() default false;

    /** Whether data-scope filtering applies to this function point. */
    boolean supportsDataScope() default true;

    /** Default data scope when no narrower/wider scope is specified by an explicit grant. */
    DataScope defaultDataScope() default DataScope.OWN;

    /** Optional canonical capability-tree route path (e.g. {@code /note-one/collab}). */
    String treeRoute() default "";

    /** Optional JSON array describing filterable/maskable data dimensions for this function. */
    String dataDimensionsJson() default "";
}
