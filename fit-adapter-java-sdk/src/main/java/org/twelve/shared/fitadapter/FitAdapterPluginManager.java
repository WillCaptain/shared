package org.twelve.shared.fitadapter;

import modelengine.fitframework.broker.Fitable;
import modelengine.fitframework.broker.Genericable;
import modelengine.fitframework.broker.GenericableRepository;
import modelengine.fitframework.broker.client.BrokerClient;
import modelengine.fitframework.broker.client.filter.route.FitableIdFilter;
import modelengine.fitframework.plugin.Plugin;
import modelengine.fitframework.plugin.sandbox.PluginExecutionGuard;
import modelengine.fitframework.runtime.FitRuntime;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;

/**
 * Reusable, domain-agnostic FIT hot-pluggable adapter manager for 12th services
 * ({@code entitir-server}, {@code user-one}, and future AIPPs).
 *
 * <p>Manages the complete lifecycle of customer-uploaded or Once-compiled Java adapter JARs
 * implementing an SPI interface {@code P} (annotated with {@code @Component} + {@code @Fitable(id)}
 * and/or registered via {@code META-INF/services/<SPI>}):
 * <ul>
 *   <li>Persists uploaded JARs to {@code pluginsDir} and stages unique scratch files in
 *       {@code runtimeScratchDir} so hot-reloading never corrupts open {@code JarFile} handles.</li>
 *   <li>Automatically injects minimal {@code FIT-INF/plugin.xml} ({@code category=user}) and
 *       {@code application.yml} ({@code fit.beans.packages}) when a plain Java SDK JAR is uploaded.</li>
 *   <li>Hot-unloads old plugins cleanly via {@code plugin.stop()} (closing {@code PluginClassLoader},
 *       deregistering plugin JDBC drivers, and flushing caches in our forked FIT runtime).</li>
 *   <li>Routes calls via FIT {@link BrokerClient} ({@code @Genericable} → {@code @Fitable(id)})
 *       with {@link ServiceLoader} fallback and optional {@link PluginExecutionGuard} timeouts.</li>
 * </ul>
 *
 * @param <P> SPI provider interface (e.g. {@code VirtualSetInterpreterProvider} or {@code OrgConnectorProvider}).
 */
public final class FitAdapterPluginManager<P> implements AutoCloseable {

    private final Path pluginsDir;
    private final Path runtimeDir;
    private final FitRuntime fitRuntime;
    private final BrokerClient brokerClient;
    private final Class<P> spiInterface;
    private final String genericableId;
    private final String pluginGroup;
    private final Function<P, String> serviceLoaderIdExtractor;
    private final Consumer<Set<String>> onAdaptersChanged;
    private final PluginExecutionGuard executionGuard;

    private final Object pluginLock = new Object();
    private final AtomicLong reloadSeq = new AtomicLong(0);
    private final Map<String, LoadedPlugin> loadedByFile = new LinkedHashMap<>();
    private final Map<String, P> serviceProviders = new ConcurrentHashMap<>();

    public FitAdapterPluginManager(
            Path pluginsDir,
            Path runtimeScratchDir,
            FitRuntime fitRuntime,
            BrokerClient brokerClient,
            Class<P> spiInterface,
            String genericableId,
            String pluginGroup,
            Function<P, String> serviceLoaderIdExtractor,
            Consumer<Set<String>> onAdaptersChanged,
            Duration defaultInvocationTimeout) throws IOException {
        this.pluginsDir = Objects.requireNonNull(pluginsDir, "pluginsDir").toAbsolutePath().normalize();
        this.runtimeDir = Objects.requireNonNull(runtimeScratchDir, "runtimeScratchDir").toAbsolutePath().normalize();
        this.fitRuntime = fitRuntime;
        this.brokerClient = brokerClient;
        this.spiInterface = Objects.requireNonNull(spiInterface, "spiInterface");
        this.genericableId = Objects.requireNonNull(genericableId, "genericableId").trim();
        this.pluginGroup = (pluginGroup == null || pluginGroup.isBlank())
                ? "org.twelve.adapter.plugin"
                : pluginGroup.trim();
        this.serviceLoaderIdExtractor = serviceLoaderIdExtractor != null
                ? serviceLoaderIdExtractor
                : p -> p.getClass().getSimpleName();
        this.onAdaptersChanged = onAdaptersChanged != null ? onAdaptersChanged : ignored -> {};
        this.executionGuard = new PluginExecutionGuard(
                (defaultInvocationTimeout == null || defaultInvocationTimeout.isNegative() || defaultInvocationTimeout.isZero())
                        ? Duration.ofSeconds(30)
                        : defaultInvocationTimeout);

        Files.createDirectories(this.pluginsDir);
        Files.createDirectories(this.runtimeDir);
        cleanRuntimeScratch();
        loadExistingJars();
    }

    public Path pluginsDir() {
        return pluginsDir;
    }

    public boolean fitEnabled() {
        return fitRuntime != null && brokerClient != null;
    }

    /**
     * Persists an uploaded adapter JAR, hot-loads (or hot-reloads) it into FIT without restarting
     * the host JVM, notifies listeners of affected adapter IDs, and returns plugin metadata.
     */
    public UploadResult uploadPlugin(String rawFileName, byte[] jarBytes) throws IOException {
        ensureFitReady();
        String fileName = sanitizeFileName(rawFileName);
        if (jarBytes == null || jarBytes.length < 4 || jarBytes[0] != 'P' || jarBytes[1] != 'K') {
            throw new IllegalArgumentException("Uploaded file is not a valid JAR/ZIP archive: " + fileName);
        }

        Set<String> affectedIds = new LinkedHashSet<>();
        LoadedPlugin loaded;
        synchronized (pluginLock) {
            Path target = pluginsDir.resolve(fileName);
            Path tmp = pluginsDir.resolve(fileName + ".uploading");
            Files.write(tmp, jarBytes);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);

            LoadedPlugin previous = loadedByFile.remove(fileName);
            if (previous != null) {
                affectedIds.addAll(previous.adapterIds);
                unloadInternal(previous);
            }

            try {
                loaded = loadJarInternal(fileName, jarBytes);
            } catch (Exception failure) {
                if (previous == null) {
                    Files.deleteIfExists(target);
                }
                throw new IllegalArgumentException(
                        "Failed to hot-load plugin JAR '" + fileName + "': " + failure.getMessage(), failure);
            }
            loadedByFile.put(fileName, loaded);
            affectedIds.addAll(loaded.adapterIds);
        }

        if (!affectedIds.isEmpty()) {
            onAdaptersChanged.accept(Set.copyOf(affectedIds));
        }

        return new UploadResult(
                loaded.fileName,
                loaded.pluginName,
                loaded.pluginVersion,
                loaded.sha256,
                loaded.adapterIds,
                loaded.loadedAt,
                availableAdapterIds());
    }

    /** Hot-unloads a previously uploaded plugin JAR and deletes it from disk. */
    public RemoveResult removePlugin(String rawFileName) throws IOException {
        String fileName = sanitizeFileName(rawFileName);
        Set<String> affectedIds = new LinkedHashSet<>();
        LoadedPlugin removed;
        synchronized (pluginLock) {
            removed = loadedByFile.remove(fileName);
            if (removed != null) {
                affectedIds.addAll(removed.adapterIds);
                unloadInternal(removed);
            }
            boolean deleted = Files.deleteIfExists(pluginsDir.resolve(fileName));
            if (removed == null && !deleted) {
                throw new NoSuchElementException("Plugin JAR not found: " + fileName);
            }
        }
        if (!affectedIds.isEmpty()) {
            onAdaptersChanged.accept(Set.copyOf(affectedIds));
        }
        return new RemoveResult(fileName, Set.copyOf(affectedIds), availableAdapterIds());
    }

    /** Returns immutable metadata snapshots for all currently loaded plugin JARs. */
    public List<PluginInfo> listPlugins() {
        List<PluginInfo> out = new ArrayList<>();
        synchronized (pluginLock) {
            for (LoadedPlugin lp : loadedByFile.values()) {
                out.add(lp.toInfo());
            }
        }
        return List.copyOf(out);
    }

    /** Returns all active adapter IDs discovered via FIT {@code @Fitable} or {@code ServiceLoader}. */
    public Set<String> availableAdapterIds() {
        Set<String> ids = new TreeSet<>();
        ids.addAll(currentFitableIds());
        ids.addAll(serviceProviders.keySet());
        return Collections.unmodifiableSet(ids);
    }

    /** Finds a registered FIT {@code @Fitable} ID matching {@code requested} (case-insensitive). */
    public Optional<String> findFitableId(String requested) {
        if (requested == null || requested.isBlank()) return Optional.empty();
        String trimmed = requested.trim();
        for (String id : currentFitableIds()) {
            if (id.equalsIgnoreCase(trimmed)) {
                return Optional.of(id);
            }
        }
        return Optional.empty();
    }

    /** Invokes the FIT {@code @Fitable} registered under {@code adapterId} via {@link BrokerClient}. */
    @SuppressWarnings("unchecked")
    public <R> Optional<R> invokeFitable(String adapterId, Object... args) {
        if (brokerClient == null) return Optional.empty();
        Optional<String> matched = findFitableId(adapterId);
        if (matched.isEmpty()) return Optional.empty();
        Object res = brokerClient
                .getRouter(spiInterface, genericableId)
                .route(new FitableIdFilter(matched.get()))
                .invoke(args);
        return Optional.ofNullable((R) res);
    }

    /** Invokes the FIT {@code @Fitable} inside {@link PluginExecutionGuard} with a hard timeout. */
    public <R> Optional<R> invokeFitableGuarded(String adapterId, Duration timeout, Object... args) throws Exception {
        if (brokerClient == null) return Optional.empty();
        Optional<String> matched = findFitableId(adapterId);
        if (matched.isEmpty()) return Optional.empty();
        ClassLoader cl = classLoaderForAdapter(matched.get()).orElse(null);
        return executionGuard.execute(matched.get(), cl, timeout, () -> invokeFitable(matched.get(), args));
    }

    /** Runs an arbitrary adapter operation with timeout enforcement and ContextClassLoader binding. */
    public <R> R executeGuarded(String adapterId, Duration timeout, Callable<R> task) throws Exception {
        ClassLoader cl = classLoaderForAdapter(adapterId).orElse(null);
        return executionGuard.execute(adapterId, cl, timeout, task);
    }

    /** Looks up a fallback {@link ServiceLoader} provider by normalized adapter ID. */
    public Optional<P> findServiceProvider(String adapterId) {
        if (adapterId == null || adapterId.isBlank()) return Optional.empty();
        return Optional.ofNullable(serviceProviders.get(normalize(adapterId)));
    }

    /** Returns the {@link ClassLoader} owning a loaded plugin file (primarily for diagnostics/tests). */
    public Optional<ClassLoader> classLoaderForFile(String rawFileName) {
        String fileName = sanitizeFileName(rawFileName);
        synchronized (pluginLock) {
            LoadedPlugin lp = loadedByFile.get(fileName);
            return lp == null || lp.plugin == null ? Optional.empty() : Optional.ofNullable(lp.plugin.pluginClassLoader());
        }
    }

    public Optional<ClassLoader> classLoaderForAdapter(String adapterId) {
        if (adapterId == null || adapterId.isBlank()) return Optional.empty();
        String norm = normalize(adapterId);
        synchronized (pluginLock) {
            for (LoadedPlugin lp : loadedByFile.values()) {
                for (String id : lp.adapterIds) {
                    if (normalize(id).equals(norm) && lp.plugin != null) {
                        return Optional.ofNullable(lp.plugin.pluginClassLoader());
                    }
                }
            }
        }
        return Optional.empty();
    }

    @Override
    public void close() {
        synchronized (pluginLock) {
            for (LoadedPlugin lp : loadedByFile.values()) {
                unloadInternal(lp);
            }
            loadedByFile.clear();
            serviceProviders.clear();
        }
        executionGuard.close();
    }

    // ── Internal FIT lifecycle helpers ────────────────────────────────────────

    private void loadExistingJars() {
        if (!fitEnabled() || !Files.isDirectory(pluginsDir)) return;
        try (var stream = Files.list(pluginsDir)) {
            List<Path> jars = stream
                    .filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".jar"))
                    .sorted()
                    .toList();
            for (Path jar : jars) {
                String fileName = jar.getFileName().toString();
                try {
                    byte[] bytes = Files.readAllBytes(jar);
                    synchronized (pluginLock) {
                        LoadedPlugin loaded = loadJarInternal(fileName, bytes);
                        loadedByFile.put(fileName, loaded);
                    }
                    System.out.println("[FitAdapterPluginManager] Loaded plugin JAR: " + fileName);
                } catch (Exception e) {
                    System.err.println("[FitAdapterPluginManager] Failed to load startup plugin "
                            + fileName + ": " + e.getMessage());
                }
            }
        } catch (IOException e) {
            System.err.println("[FitAdapterPluginManager] Failed scanning " + pluginsDir + ": " + e.getMessage());
        }
    }

    private LoadedPlugin loadJarInternal(String fileName, byte[] jarBytes) throws IOException {
        Set<String> fitablesBefore = currentFitableIds();
        Path runtimeJar = prepareRuntimeJar(fileName, jarBytes);
        URL runtimeUrl = runtimeJar.toUri().toURL();

        Plugin plugin = fitRuntime.root().children().add(runtimeUrl);
        try {
            plugin.start();
        } catch (Throwable t) {
            try {
                fitRuntime.root().children().remove(runtimeUrl);
            } catch (Exception ignored) {
            }
            try {
                plugin.stop();
            } catch (Exception ignored) {
            }
            try {
                plugin.dispose();
            } catch (Exception ignored) {
            }
            Files.deleteIfExists(runtimeJar);
            throw new IllegalStateException("Plugin failed to start: " + t.getMessage(), t);
        }

        Set<String> discoveredIds = new LinkedHashSet<>();

        Set<String> fitablesAfter = currentFitableIds();
        for (String id : fitablesAfter) {
            if (!fitablesBefore.contains(id)) {
                discoveredIds.add(id);
            }
        }

        List<String> slKeys = new ArrayList<>();
        try {
            ServiceLoader<P> loader = ServiceLoader.load(spiInterface, plugin.pluginClassLoader());
            for (P provider : loader) {
                URL codeLoc = provider.getClass().getProtectionDomain() != null
                        && provider.getClass().getProtectionDomain().getCodeSource() != null
                        ? provider.getClass().getProtectionDomain().getCodeSource().getLocation()
                        : null;
                if (codeLoc == null || !runtimeUrl.equals(codeLoc)) continue;
                String rawId = serviceLoaderIdExtractor.apply(provider);
                String key = normalize(rawId);
                if (!key.isEmpty()) {
                    serviceProviders.put(key, provider);
                    slKeys.add(key);
                    discoveredIds.add(rawId.trim());
                }
            }
        } catch (Throwable ignored) {
            // FIT @Fitable-only plugins don't need META-INF/services
        }

        if (discoveredIds.isEmpty()) {
            System.err.println("[FitAdapterPluginManager] WARNING: no " + spiInterface.getSimpleName()
                    + " (@Fitable or META-INF/services) discovered in " + fileName);
        }
        String pluginName = plugin.metadata() != null ? plugin.metadata().name() : stripJar(fileName);
        String pluginVersion = plugin.metadata() != null ? plugin.metadata().version() : "1.0.0";
        return new LoadedPlugin(
                fileName,
                pluginName,
                pluginVersion,
                sha256Hex(jarBytes),
                runtimeUrl,
                runtimeJar,
                plugin,
                Set.copyOf(discoveredIds),
                List.copyOf(slKeys),
                Instant.now());
    }

    private void unloadInternal(LoadedPlugin entry) {
        for (String slKey : entry.serviceLoaderKeys) {
            serviceProviders.remove(slKey);
        }
        try {
            Plugin removed = fitRuntime.root().children().remove(entry.runtimeUrl);
            Plugin target = removed != null ? removed : entry.plugin;
            if (target != null) {
                target.stop();
                target.dispose();
            }
        } catch (Exception e) {
            System.err.println("[FitAdapterPluginManager] Error unloading " + entry.fileName + ": " + e.getMessage());
        }
        try {
            Files.deleteIfExists(entry.runtimeJar);
        } catch (IOException ignored) {
        }
    }

    private Path prepareRuntimeJar(String fileName, byte[] jarBytes) throws IOException {
        String base = stripJar(fileName);
        long seq = reloadSeq.incrementAndGet();
        Path runtimeJar = runtimeDir.resolve(base + "-" + seq + ".jar");
        JarInspection info = inspectJar(jarBytes);
        if (info.hasPluginXml && info.hasApplicationConfig) {
            Files.write(runtimeJar, jarBytes);
            return runtimeJar;
        }
        String safeName = base.replaceAll("[^A-Za-z0-9._-]", "-");
        String hierarchical = safeName.replace('-', '.');
        String pluginXml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<plugin>\n"
                + "    <group>" + pluginGroup + "</group>\n"
                + "    <name>" + safeName + "</name>\n"
                + "    <hierarchicalNames>" + hierarchical + "</hierarchicalNames>\n"
                + "    <version>1.0." + seq + "</version>\n"
                + "    <category>user</category>\n"
                + "    <level>4</level>\n"
                + "</plugin>\n";
        StringBuilder appYml = new StringBuilder("fit:\n  beans:\n    packages:\n");
        for (String pkg : info.packages) {
            appYml.append("      - ").append(pkg).append('\n');
        }
        try (JarInputStream in = new JarInputStream(new ByteArrayInputStream(jarBytes));
             JarOutputStream out = new JarOutputStream(Files.newOutputStream(runtimeJar))) {
            if (in.getManifest() != null) {
                out.putNextEntry(new JarEntry("META-INF/MANIFEST.MF"));
                in.getManifest().write(out);
                out.closeEntry();
            }
            Set<String> writtenDirs = new HashSet<>();
            JarEntry entry;
            byte[] buf = new byte[8192];
            while ((entry = in.getNextJarEntry()) != null) {
                String name = entry.getName();
                if ("META-INF/MANIFEST.MF".equalsIgnoreCase(name)) continue;
                if (entry.isDirectory()) {
                    if (writtenDirs.add(name)) {
                        out.putNextEntry(new JarEntry(name));
                        out.closeEntry();
                    }
                    continue;
                }
                ensureParentDirs(out, name, writtenDirs);
                out.putNextEntry(new JarEntry(name));
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                out.closeEntry();
            }
            if (!info.hasPluginXml) {
                ensureParentDirs(out, "FIT-INF/plugin.xml", writtenDirs);
                out.putNextEntry(new JarEntry("FIT-INF/plugin.xml"));
                out.write(pluginXml.getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
            if (!info.hasApplicationConfig && !info.packages.isEmpty()) {
                out.putNextEntry(new JarEntry("application.yml"));
                out.write(appYml.toString().getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return runtimeJar;
    }

    private Set<String> currentFitableIds() {
        Set<String> ids = new LinkedHashSet<>();
        if (fitRuntime != null) {
            try {
                for (var factory : fitRuntime.root().container().all(GenericableRepository.class)) {
                    GenericableRepository repo = factory.get();
                    if (repo == null) continue;
                    for (var entry : repo.getAll().entrySet()) {
                        if (!genericableId.equals(entry.getKey().genericableId())) continue;
                        Genericable g = entry.getValue();
                        if (g == null || g.fitables() == null) continue;
                        for (Fitable f : g.fitables()) {
                            if (f != null && f.id() != null && !f.id().isBlank()) {
                                ids.add(f.id());
                            }
                        }
                    }
                }
            } catch (RuntimeException e) {
                System.err.println("[FitAdapterPluginManager] GenericableRepository scan error: " + e);
            }
        }
        if (ids.isEmpty() && brokerClient != null) {
            try {
                Genericable genericable = brokerClient.getGenericable(spiInterface, genericableId);
                if (genericable != null && genericable.fitables() != null) {
                    for (Fitable f : genericable.fitables()) {
                        if (f != null && f.id() != null && !f.id().isBlank()) {
                            ids.add(f.id());
                        }
                    }
                }
            } catch (RuntimeException ignored) {
            }
        }
        return ids;
    }

    private void ensureFitReady() {
        if (!fitEnabled()) {
            throw new IllegalStateException("FIT runtime is not enabled in this server instance");
        }
    }

    private void cleanRuntimeScratch() {
        try (var stream = Files.list(runtimeDir)) {
            stream.forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    private static void ensureParentDirs(JarOutputStream out, String entryName, Set<String> writtenDirs)
            throws IOException {
        int idx = 0;
        while ((idx = entryName.indexOf('/', idx)) >= 0) {
            String dir = entryName.substring(0, idx + 1);
            if (writtenDirs.add(dir)) {
                out.putNextEntry(new JarEntry(dir));
                out.closeEntry();
            }
            idx++;
        }
    }

    private record JarInspection(boolean hasPluginXml, boolean hasApplicationConfig, Set<String> packages) {}

    private static JarInspection inspectJar(byte[] jarBytes) throws IOException {
        boolean hasPluginXml = false;
        boolean hasAppConfig = false;
        Set<String> packages = new LinkedHashSet<>();
        try (JarInputStream in = new JarInputStream(new ByteArrayInputStream(jarBytes))) {
            JarEntry entry;
            while ((entry = in.getNextJarEntry()) != null) {
                String name = entry.getName();
                if ("FIT-INF/plugin.xml".equals(name)) hasPluginXml = true;
                if ("application.yml".equals(name) || "application.yaml".equals(name)
                        || "application.properties".equals(name)) {
                    hasAppConfig = true;
                }
                if (!entry.isDirectory() && name.endsWith(".class") && !name.contains("$")
                        && !name.startsWith("META-INF/") && !name.startsWith("FIT-INF/")) {
                    int lastSlash = name.lastIndexOf('/');
                    if (lastSlash > 0) {
                        packages.add(name.substring(0, lastSlash).replace('/', '.'));
                    }
                }
            }
        }
        return new JarInspection(hasPluginXml, hasAppConfig, packages);
    }

    public static String sanitizeFileName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("filename is required");
        }
        String name = Path.of(raw.trim()).getFileName().toString();
        if (name.contains("..") || name.contains("/") || name.contains("\\")) {
            throw new IllegalArgumentException("Invalid plugin filename: " + raw);
        }
        if (!name.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            name = name + ".jar";
        }
        return name;
    }

    private static String stripJar(String fileName) {
        return fileName.toLowerCase(Locale.ROOT).endsWith(".jar")
                ? fileName.substring(0, fileName.length() - 4)
                : fileName;
    }

    private static String normalize(String id) {
        return id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** Public metadata snapshot for a loaded plugin JAR. */
    public record PluginInfo(
            String file,
            String pluginName,
            String version,
            String sha256,
            Set<String> adapterIds,
            Instant loadedAt) {
        public Map<String, Object> toMap(String idsKey) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("file", file);
            m.put("plugin_name", pluginName);
            m.put("version", version);
            m.put("sha256", sha256);
            m.put(idsKey == null || idsKey.isBlank() ? "adapter_ids" : idsKey, new ArrayList<>(adapterIds));
            m.put("loaded_at", loadedAt.toString());
            return m;
        }
    }

    /** Result of uploading / hot-reloading a plugin JAR. */
    public record UploadResult(
            String file,
            String pluginName,
            String version,
            String sha256,
            Set<String> adapterIds,
            Instant loadedAt,
            Set<String> availableAdapterIds) {
        public Map<String, Object> toMap(String idsKey, String availableKey) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "loaded");
            out.put("file", file);
            out.put("plugin_name", pluginName);
            out.put("version", version);
            out.put("sha256", sha256);
            out.put(idsKey == null || idsKey.isBlank() ? "adapter_ids" : idsKey, new ArrayList<>(adapterIds));
            out.put("loaded_at", loadedAt.toString());
            out.put(availableKey == null || availableKey.isBlank() ? "available_adapters" : availableKey,
                    new ArrayList<>(availableAdapterIds));
            return out;
        }
    }

    /** Result of removing / hot-unloading a plugin JAR. */
    public record RemoveResult(
            String file,
            Set<String> removedAdapterIds,
            Set<String> availableAdapterIds) {
        public Map<String, Object> toMap(String removedIdsKey, String availableKey) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "unloaded");
            out.put("file", file);
            out.put(removedIdsKey == null || removedIdsKey.isBlank() ? "removed_adapter_ids" : removedIdsKey,
                    new ArrayList<>(removedAdapterIds));
            out.put(availableKey == null || availableKey.isBlank() ? "available_adapters" : availableKey,
                    new ArrayList<>(availableAdapterIds));
            return out;
        }
    }

    private record LoadedPlugin(
            String fileName,
            String pluginName,
            String pluginVersion,
            String sha256,
            URL runtimeUrl,
            Path runtimeJar,
            Plugin plugin,
            Set<String> adapterIds,
            List<String> serviceLoaderKeys,
            Instant loadedAt) {
        PluginInfo toInfo() {
            return new PluginInfo(fileName, pluginName, pluginVersion, sha256, adapterIds, loadedAt);
        }
    }
}
