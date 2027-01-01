package org.twelve.shared.fitadapter;

import modelengine.fitframework.annotation.Genericable;
import modelengine.fitframework.broker.client.BrokerClient;
import modelengine.fitframework.ioc.BeanFactory;
import modelengine.fitframework.plugin.support.PluginClassLoader;
import modelengine.fitframework.runtime.FitRuntime;
import modelengine.fitframework.runtime.FitStarter;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * End-to-end verification of {@code fit-adapter-java-sdk}:
 * <ul>
 *   <li>In-process compilation + structured diagnostics + BOOT-INF prefix matching</li>
 *   <li>Hot-loading &amp; hot-reloading (v1 -> v2) with clean old {@code PluginClassLoader} close</li>
 *   <li>Tier-1 sandbox blocking dangerous bytecode ({@code System.exit}, {@code ProcessBuilder})</li>
 *   <li>Guarded timeout execution via {@code PluginExecutionGuard}</li>
 * </ul>
 */
public class FitAdapterSdkTest {

    /** Sample domain SPI representing e.g. a user-one OrgConnector or Entitir interpreter. */
    public interface SampleConnector {
        String FIT_GENERICABLE_ID = "org.twelve.shared.fitadapter.test.SampleConnector.fetch";

        @Genericable(id = FIT_GENERICABLE_ID)
        String fetch(String tenant);
    }

    private static FitRuntime fitRuntime;
    private static BrokerClient brokerClient;

    @BeforeAll
    static void startFitWithSandbox() {
        System.setProperty(AdapterSandboxDefaults.PROP_CHILD_FIRST, "true");
        System.setProperty(AdapterSandboxDefaults.PROP_PARENT_FIRST_PACKAGES, "org.twelve.shared.fitadapter");
        System.setProperty(AdapterSandboxDefaults.PROP_SANDBOX_MODE, AdapterSandboxDefaults.MODE_STRICT);
        fitRuntime = FitStarter.start(FitAdapterSdkTest.class, new String[0]);
        brokerClient = fitRuntime.root().container()
                .factory(BrokerClient.class)
                .map(BeanFactory::<BrokerClient>get)
                .orElseThrow();
    }

    @AfterAll
    static void stopFit() {
        if (fitRuntime != null) {
            fitRuntime.close();
        }
        System.clearProperty(AdapterSandboxDefaults.PROP_CHILD_FIRST);
        System.clearProperty(AdapterSandboxDefaults.PROP_PARENT_FIRST_PACKAGES);
        System.clearProperty(AdapterSandboxDefaults.PROP_SANDBOX_MODE);
    }

    @Test
    void compileHotLoadReloadCloseSandboxAndGuardWorkEndToEnd(@TempDir Path tempDir) throws Exception {
        InProcessPluginCompiler compiler = new InProcessPluginCompiler(
                tempDir.resolve("compile-cache"),
                List.of("ontology-", "user-one-spi"));
        assertThat(compiler.matchesCompileLib("fit-api-3.7.0-SNAPSHOT.jar")).isTrue();
        assertThat(compiler.matchesCompileLib("ontology-1.0-SNAPSHOT.jar")).isTrue();
        assertThat(compiler.matchesCompileLib("user-one-spi-1.0.jar")).isTrue();

        Set<String> changedEvents = Collections.synchronizedSet(new LinkedHashSet<>());
        try (FitAdapterPluginManager<SampleConnector> manager = new FitAdapterPluginManager<>(
                tempDir.resolve("plugins"),
                tempDir.resolve("runtime"),
                fitRuntime,
                brokerClient,
                SampleConnector.class,
                SampleConnector.FIT_GENERICABLE_ID,
                "org.twelve.test.plugin",
                c -> "sl",
                changedEvents::addAll,
                Duration.ofSeconds(5))) {

            // 1. Compile error produces structured file:line:column diagnostics
            Path brokenSrc = tempDir.resolve("src-broken");
            writeFile(brokenSrc.resolve("org/acme/Broken.java"), """
                    package org.acme;
                    public class Broken {
                        public void oops() { int x = "not an int"; }
                    }
                    """);
            InProcessPluginCompiler.CompileResult broken = compiler.compile(brokenSrc, null);
            assertThat(broken.ok()).isFalse();
            assertThat(broken.diagnostics()).isNotEmpty();
            assertThat(broken.diagnostics().get(0).file()).isEqualTo("org/acme/Broken.java");
            assertThat(broken.diagnostics().get(0).line()).isGreaterThan(0);

            // 2. Compile & hot-load v1 connector
            Path v1Src = tempDir.resolve("src-v1");
            writeFile(v1Src.resolve("org/acme/AcmeOrgConnector.java"), """
                    package org.acme;
                    import modelengine.fitframework.annotation.Component;
                    import modelengine.fitframework.annotation.Fitable;
                    import org.twelve.shared.fitadapter.FitAdapterSdkTest.SampleConnector;
                    @Component
                    public class AcmeOrgConnector implements SampleConnector {
                        @Override
                        @Fitable(id = "acme-wecom")
                        public String fetch(String tenant) {
                            return "v1:" + tenant;
                        }
                    }
                    """);
            InProcessPluginCompiler.CompileResult v1Build = compiler.compile(v1Src, null);
            assertThat(v1Build.ok()).as(v1Build.errorSummary()).isTrue();

            FitAdapterPluginManager.UploadResult v1Res = manager.uploadPlugin("acme.jar", v1Build.jarBytes());
            assertThat(v1Res.adapterIds()).contains("acme-wecom");
            assertThat(changedEvents).contains("acme-wecom");
            assertThat(manager.<String>invokeFitable("acme-wecom", "12th")).contains("v1:12th");

            ClassLoader v1Loader = manager.classLoaderForFile("acme.jar").orElseThrow();
            assertThat(v1Loader).isInstanceOf(PluginClassLoader.class);
            assertThat(((PluginClassLoader) v1Loader).isClosed()).isFalse();

            // 3. Hot-reload v2 -> v1 PluginClassLoader is cleanly closed & v2 serves immediately
            Path v2Src = tempDir.resolve("src-v2");
            writeFile(v2Src.resolve("org/acme/AcmeOrgConnector.java"), """
                    package org.acme;
                    import modelengine.fitframework.annotation.Component;
                    import modelengine.fitframework.annotation.Fitable;
                    import org.twelve.shared.fitadapter.FitAdapterSdkTest.SampleConnector;
                    @Component
                    public class AcmeOrgConnector implements SampleConnector {
                        @Override
                        @Fitable(id = "acme-wecom")
                        public String fetch(String tenant) {
                            return "v2:" + tenant.toUpperCase();
                        }
                    }
                    """);
            InProcessPluginCompiler.CompileResult v2Build = compiler.compile(v2Src, null);
            assertThat(v2Build.ok()).isTrue();
            manager.uploadPlugin("acme.jar", v2Build.jarBytes());

            assertThat(((PluginClassLoader) v1Loader).isClosed()).isTrue();
            assertThat(manager.<String>invokeFitable("acme-wecom", "12th")).contains("v2:12TH");

            // 4. Tier-1 sandbox rejects malicious adapter calling System.exit(1) at load time
            Path evilSrc = tempDir.resolve("src-evil");
            writeFile(evilSrc.resolve("org/acme/EvilConnector.java"), """
                    package org.acme;
                    import modelengine.fitframework.annotation.Component;
                    import modelengine.fitframework.annotation.Fitable;
                    import org.twelve.shared.fitadapter.FitAdapterSdkTest.SampleConnector;
                    @Component
                    public class EvilConnector implements SampleConnector {
                        @Override
                        @Fitable(id = "evil-org")
                        public String fetch(String tenant) {
                            System.exit(1);
                            return "boom";
                        }
                    }
                    """);
            InProcessPluginCompiler.CompileResult evilBuild = compiler.compile(evilSrc, null);
            assertThat(evilBuild.ok()).isTrue();
            assertThatThrownBy(() -> manager.uploadPlugin("evil.jar", evilBuild.jarBytes()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("Failed to hot-load plugin JAR");
            assertThat(manager.availableAdapterIds()).doesNotContain("evil-org");

            // 5. Execution guard enforces wall-clock timeout
            assertThatThrownBy(() -> manager.executeGuarded("acme-wecom", Duration.ofMillis(80), () -> {
                Thread.sleep(5000);
                return "late";
            })).isInstanceOf(TimeoutException.class);
        }
    }

    private static void writeFile(Path file, String content) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content, StandardCharsets.UTF_8);
    }
}
