package org.twelve.shared.fitadapter;

import javax.tools.*;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

/**
 * Reusable in-process {@code javac} compiler + Spring Boot {@code BOOT-INF/lib/} SPI JAR
 * extractor + FIT plugin JAR packager.
 *
 * <p>Shared by {@code entitir-server} (VirtualSetInterpreter plugins), {@code user-one}
 * (organization/directory connectors), and future AIPPs so Once or engineers can edit, compile,
 * diagnose, and hot-deploy multi-file Java adapters with zero external Maven/Gradle invocation.
 */
public final class InProcessPluginCompiler {

    /** Common compile-time library prefixes extracted from Spring Boot fat JARs. */
    public static final List<String> DEFAULT_BOOT_INF_PREFIXES = List.of(
            "fit-",
            "fit-adapter-java-sdk",
            "jackson-",
            "slf4j-api",
            "jakarta.annotation",
            "jsr305"
    );

    private final Path compileCacheDir;
    private final List<String> bootInfLibPrefixes;

    private final Object cpLock = new Object();
    private volatile List<String> cachedBaseClasspath;

    public InProcessPluginCompiler(Path compileCacheDir, Collection<String> extraBootInfPrefixes) {
        this.compileCacheDir = Objects.requireNonNull(compileCacheDir, "compileCacheDir")
                .toAbsolutePath().normalize();
        LinkedHashSet<String> prefixes = new LinkedHashSet<>(DEFAULT_BOOT_INF_PREFIXES);
        if (extraBootInfPrefixes != null) {
            for (String p : extraBootInfPrefixes) {
                if (p != null && !p.isBlank()) {
                    prefixes.add(p.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        this.bootInfLibPrefixes = List.copyOf(prefixes);
    }

    /**
     * Compiles all {@code .java} files under {@code srcRoot} and packages compiled classes plus
     * non-Markdown resource files into an in-memory JAR byte array.
     *
     * @param srcRoot Root directory containing Java sources and optional resource files.
     * @param extraLibsDir Optional directory of additional third-party {@code .jar} dependencies.
     * @return Structured {@link CompileResult} with either {@code jarBytes} or compiler diagnostics.
     */
    public CompileResult compile(Path srcRoot, Path extraLibsDir) throws IOException {
        long startMs = System.currentTimeMillis();
        if (srcRoot == null || !Files.isDirectory(srcRoot)) {
            return CompileResult.failure(
                    "No Java source directory found.",
                    List.of(),
                    System.currentTimeMillis() - startMs);
        }

        List<Path> javaFiles = new ArrayList<>();
        List<Path> resourceFiles = new ArrayList<>();
        try (var walk = Files.walk(srcRoot)) {
            walk.filter(Files::isRegularFile).sorted().forEach(p -> {
                if (p.getFileName().toString().endsWith(".java")) {
                    javaFiles.add(p);
                } else {
                    resourceFiles.add(p);
                }
            });
        }
        if (javaFiles.isEmpty()) {
            return CompileResult.failure(
                    "No .java source files found in plugin workspace.",
                    List.of(),
                    System.currentTimeMillis() - startMs);
        }

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            return CompileResult.failure(
                    "Java compiler (javac) is not available on this JVM. Run on a full JDK (not a JRE).",
                    List.of(),
                    System.currentTimeMillis() - startMs);
        }

        Path buildOut = Files.createTempDirectory("fit-adapter-build-");
        try {
            List<String> cpEntries = buildClasspath(extraLibsDir);
            String cp = String.join(File.pathSeparator, cpEntries);

            DiagnosticCollector<JavaFileObject> collector = new DiagnosticCollector<>();
            boolean compiled;
            try (StandardJavaFileManager fm = compiler.getStandardFileManager(
                    collector, Locale.ROOT, StandardCharsets.UTF_8)) {
                Iterable<? extends JavaFileObject> units = fm.getJavaFileObjectsFromPaths(javaFiles);
                List<String> options = List.of(
                        "-encoding", "UTF-8",
                        "-proc:none",
                        "-g",
                        "-cp", cp,
                        "-d", buildOut.toString()
                );
                JavaCompiler.CompilationTask task = compiler.getTask(null, fm, collector, options, null, units);
                compiled = Boolean.TRUE.equals(task.call());
            }

            List<CompileDiagnostic> diagnostics = formatDiagnostics(srcRoot, collector.getDiagnostics());
            long elapsed = System.currentTimeMillis() - startMs;
            if (!compiled) {
                return CompileResult.failure(summarizeErrors(diagnostics), diagnostics, elapsed);
            }

            byte[] jarBytes = packageJar(buildOut, srcRoot, resourceFiles);
            List<String> compiledPaths = javaFiles.stream()
                    .map(p -> srcRoot.relativize(p).toString().replace('\\', '/'))
                    .toList();
            return new CompileResult(true, jarBytes, compiledPaths, diagnostics, "", elapsed);
        } finally {
            deleteRecursivelyQuietly(buildOut);
        }
    }

    /** Tests whether a {@code BOOT-INF/lib/<jarName>} entry matches this compiler's SPI prefixes. */
    public boolean matchesCompileLib(String jarName) {
        if (jarName == null || jarName.isBlank()) return false;
        String lower = jarName.toLowerCase(Locale.ROOT);
        for (String prefix : bootInfLibPrefixes) {
            if (lower.startsWith(prefix)) return true;
        }
        return false;
    }

    private List<String> buildClasspath(Path extraLibsDir) throws IOException {
        List<String> cp = new ArrayList<>(resolveBaseClasspath());
        if (extraLibsDir != null && Files.isDirectory(extraLibsDir)) {
            try (var stream = Files.list(extraLibsDir)) {
                stream.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".jar"))
                        .sorted()
                        .forEach(p -> cp.add(p.toAbsolutePath().toString()));
            }
        }
        return cp;
    }

    private List<String> resolveBaseClasspath() throws IOException {
        List<String> existing = cachedBaseClasspath;
        if (existing != null) return existing;
        synchronized (cpLock) {
            if (cachedBaseClasspath != null) return cachedBaseClasspath;
            LinkedHashSet<String> entries = new LinkedHashSet<>();
            String rawCp = System.getProperty("java.class.path", "");
            for (String part : rawCp.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
                if (part == null || part.isBlank()) continue;
                Path p = Path.of(part).toAbsolutePath().normalize();
                if (!Files.exists(p)) continue;
                entries.add(p.toString());
                if (Files.isRegularFile(p) && p.getFileName().toString().endsWith(".jar")) {
                    extractBootInfCompileLibsIfPresent(p, entries);
                }
            }
            cachedBaseClasspath = List.copyOf(entries);
            return cachedBaseClasspath;
        }
    }

    private void extractBootInfCompileLibsIfPresent(Path fatJar, Set<String> entries) {
        try (JarFile jf = new JarFile(fatJar.toFile())) {
            if (jf.getEntry("BOOT-INF/lib/") == null) return;
            long stamp = Files.size(fatJar) ^ Files.getLastModifiedTime(fatJar).toMillis();
            Path dir = compileCacheDir.resolve("v-" + Long.toUnsignedString(stamp));
            Files.createDirectories(dir);
            var enumEntries = jf.entries();
            while (enumEntries.hasMoreElements()) {
                JarEntry je = enumEntries.nextElement();
                String name = je.getName();
                if (je.isDirectory() || !name.startsWith("BOOT-INF/lib/") || !name.endsWith(".jar")) continue;
                String jarName = name.substring("BOOT-INF/lib/".length());
                if (!matchesCompileLib(jarName)) continue;
                Path outFile = dir.resolve(jarName);
                if (!Files.isRegularFile(outFile) || Files.size(outFile) != je.getSize()) {
                    try (var in = jf.getInputStream(je)) {
                        Files.copy(in, outFile, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
                entries.add(outFile.toAbsolutePath().toString());
            }
        } catch (IOException ignored) {
        }
    }

    private static byte[] packageJar(Path classesDir, Path srcRoot, List<Path> resourceFiles) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        Set<String> written = new HashSet<>();
        try (JarOutputStream jos = new JarOutputStream(baos)) {
            try (var walk = Files.walk(classesDir)) {
                List<Path> classFiles = walk.filter(Files::isRegularFile).sorted().toList();
                for (Path cf : classFiles) {
                    String entry = classesDir.relativize(cf).toString().replace('\\', '/');
                    ensureParentDirs(jos, written, entry);
                    if (written.add(entry)) {
                        jos.putNextEntry(new JarEntry(entry));
                        jos.write(Files.readAllBytes(cf));
                        jos.closeEntry();
                    }
                }
            }
            for (Path rf : resourceFiles) {
                String rel = srcRoot.relativize(rf).toString().replace('\\', '/');
                if (rel.startsWith("resources/")) rel = rel.substring("resources/".length());
                else if (rel.startsWith("src/main/resources/")) rel = rel.substring("src/main/resources/".length());
                if (rel.isBlank() || rel.endsWith(".md")) continue;
                ensureParentDirs(jos, written, rel);
                if (written.add(rel)) {
                    jos.putNextEntry(new JarEntry(rel));
                    jos.write(Files.readAllBytes(rf));
                    jos.closeEntry();
                }
            }
        }
        return baos.toByteArray();
    }

    private static void ensureParentDirs(JarOutputStream jos, Set<String> written, String entry) throws IOException {
        int idx = 0;
        while ((idx = entry.indexOf('/', idx)) >= 0) {
            String dir = entry.substring(0, idx + 1);
            if (written.add(dir)) {
                jos.putNextEntry(new JarEntry(dir));
                jos.closeEntry();
            }
            idx++;
        }
    }

    private static List<CompileDiagnostic> formatDiagnostics(
            Path srcRoot, List<Diagnostic<? extends JavaFileObject>> list) {
        List<CompileDiagnostic> out = new ArrayList<>();
        Path normRoot = srcRoot.toAbsolutePath().normalize();
        for (Diagnostic<? extends JavaFileObject> d : list) {
            String kind = d.getKind().name().toLowerCase(Locale.ROOT);
            String file = "";
            if (d.getSource() != null) {
                try {
                    Path sp = Path.of(d.getSource().toUri()).toAbsolutePath().normalize();
                    file = sp.startsWith(normRoot)
                            ? normRoot.relativize(sp).toString().replace('\\', '/')
                            : sp.getFileName().toString();
                } catch (Exception ignored) {
                    file = d.getSource().getName();
                }
            }
            out.add(new CompileDiagnostic(kind, file, d.getLineNumber(), d.getColumnNumber(), d.getMessage(Locale.ROOT)));
        }
        return List.copyOf(out);
    }

    private static String summarizeErrors(List<CompileDiagnostic> diags) {
        List<String> lines = new ArrayList<>();
        for (CompileDiagnostic d : diags) {
            if (!"error".equals(d.kind())) continue;
            lines.add((d.file().isEmpty() ? "" : d.file() + ":" + d.line() + ": ") + d.message());
            if (lines.size() >= 5) break;
        }
        return lines.isEmpty() ? "Compilation failed." : String.join("\n", lines);
    }

    private static void deleteRecursivelyQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (var walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    /** Single structured javac diagnostic. */
    public record CompileDiagnostic(String kind, String file, long line, long column, String message) {
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", kind);
            m.put("file", file);
            m.put("line", line);
            m.put("column", column);
            m.put("message", message);
            return m;
        }
    }

    /** Result of an in-process compilation run. */
    public record CompileResult(
            boolean ok,
            byte[] jarBytes,
            List<String> compiledFiles,
            List<CompileDiagnostic> diagnostics,
            String errorSummary,
            long durationMs) {
        static CompileResult failure(String error, List<CompileDiagnostic> diagnostics, long durationMs) {
            return new CompileResult(false, new byte[0], List.of(), diagnostics, error, durationMs);
        }

        public List<Map<String, Object>> diagnosticsAsMaps() {
            return diagnostics.stream().map(CompileDiagnostic::toMap).toList();
        }
    }
}
