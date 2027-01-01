package org.twelve.shared.fitadapter;

import modelengine.fitframework.plugin.sandbox.PluginSandboxPolicy;
import modelengine.fitframework.plugin.support.PluginIsolationConfig;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Shared defaults for enabling FIT's child-first third-party SDK isolation and Tier-1 bytecode
 * sandbox on {@code PluginCategory.USER} adapter plugins across 12th services
 * ({@code entitir-server}, {@code user-one}, and future AIPPs).
 *
 * <p>Call {@link #applySystemDefaultsIfUnset(String, boolean, Collection)} before
 * {@code SpringApplication.run(...)} or {@code FitStarter.start(...)}. Explicit JVM system
 * properties ({@code -Dfit.plugin.sandbox.mode=...}) always take precedence.
 */
public final class AdapterSandboxDefaults {

    public static final String PROP_CHILD_FIRST = "fit.plugin.isolation.child-first";
    public static final String PROP_PARENT_FIRST_PACKAGES = "fit.plugin.isolation.parent-first-packages";
    public static final String PROP_SANDBOX_MODE = "fit.plugin.sandbox.mode";
    public static final String PROP_SANDBOX_ALLOW_FS = "fit.plugin.sandbox.allow-filesystem";
    public static final String PROP_SANDBOX_ALLOW_ENV = "fit.plugin.sandbox.allow-env";

    public static final String MODE_OFF = "off";
    public static final String MODE_STRICT = "strict";
    public static final String MODE_DB = "db";

    /** Common 12th SPI prefixes that must stay parent-first so contracts never split across loaders. */
    public static final List<String> COMMON_PARENT_FIRST_PACKAGES = List.of(
            "org.twelve.shared",
            "org.twelve.aipp"
    );

    private AdapterSandboxDefaults() {}

    /**
     * Applies recommended child-first isolation and Tier-1 sandbox properties via JVM system
     * properties when not already explicitly configured by the operator.
     *
     * @param sandboxMode Recommended mode ({@code "strict"}, {@code "db"}, or {@code "off"}).
     * @param childFirst Whether {@code USER} plugins should load bundled SDKs child-first.
     * @param hostSpiPackages Additional host SPI package prefixes to keep parent-first
     *                        (e.g. {@code org.twelve.entitir.ontology.spi}, {@code org.twelve.userone.spi}).
     */
    public static void applySystemDefaultsIfUnset(
            String sandboxMode,
            boolean childFirst,
            Collection<String> hostSpiPackages) {
        if (System.getProperty(PROP_CHILD_FIRST) == null) {
            System.setProperty(PROP_CHILD_FIRST, Boolean.toString(childFirst));
        }
        if (System.getProperty(PROP_PARENT_FIRST_PACKAGES) == null) {
            Set<String> pkgs = new LinkedHashSet<>(COMMON_PARENT_FIRST_PACKAGES);
            if (hostSpiPackages != null) {
                for (String p : hostSpiPackages) {
                    if (p != null && !p.isBlank()) {
                        pkgs.add(p.trim());
                    }
                }
            }
            System.setProperty(PROP_PARENT_FIRST_PACKAGES, String.join(",", pkgs));
        }
        if (System.getProperty(PROP_SANDBOX_MODE) == null
                && sandboxMode != null && !sandboxMode.isBlank()) {
            System.setProperty(PROP_SANDBOX_MODE, sandboxMode.trim());
        }
    }

    /** Builds a programmatic {@link PluginIsolationConfig} for direct {@code PluginClassLoader} use. */
    public static PluginIsolationConfig buildIsolationConfig(
            String pluginName,
            boolean childFirst,
            Collection<String> hostSpiPackages,
            PluginSandboxPolicy sandboxPolicy) {
        PluginIsolationConfig.Builder b = PluginIsolationConfig.builder()
                .pluginName(pluginName)
                .childFirst(childFirst)
                .parentFirstPackages(COMMON_PARENT_FIRST_PACKAGES)
                .sandboxPolicy(sandboxPolicy == null ? PluginSandboxPolicy.strictAdapter() : sandboxPolicy);
        if (hostSpiPackages != null) {
            b.parentFirstPackages(hostSpiPackages.stream()
                    .filter(s -> s != null && !s.isBlank())
                    .collect(Collectors.toList()));
        }
        return b.build();
    }
}
