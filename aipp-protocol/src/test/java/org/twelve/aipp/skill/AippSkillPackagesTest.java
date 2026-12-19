package org.twelve.aipp.skill;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.JarURLConnection;
import java.net.URI;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AippSkillPackagesTest {

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void scanningSkillsKeepsOtherResourceReadersOpen(boolean discover, @TempDir Path dir) throws Exception {
        Path jar = dir.resolve("app.jar");
        try (var out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (String name : List.of("skills/", "skills/demo/", "skills/demo/SKILL.md", "aipp-app.json")) {
                out.putNextEntry(new JarEntry(name));
                if (!name.endsWith("/")) out.write(42);
                out.closeEntry();
            }
        }
        var url = jar.toUri().toURL();
        var manifest = (JarURLConnection) URI.create("jar:" + url + "!/aipp-app.json").toURL().openConnection();
        manifest.setUseCaches(true);
        try (var loader = new URLClassLoader(new java.net.URL[]{url}, null);
             var reader = manifest.getInputStream()) {
            if (discover) {
                assertThat(AippSkillPackages.discoverSkillIds(loader)).containsExactly("demo");
            } else {
                assertThat(AippSkillPackages.listPackageFiles(loader, "demo")).isNotEmpty();
            }
            assertThat(reader.read()).isEqualTo(42);
        } finally {
            manifest.getJarFile().close();
        }
    }

    @Test
    void discoverAndBuildIndexFromClasspathSkill() throws Exception {
        ClassLoader cl = AippSkillPackagesTest.class.getClassLoader();
        List<String> ids = AippSkillPackages.discoverSkillIds(cl);
        assertThat(ids).contains("demo_skill");

        String md = AippSkillPackages.readPlaybook(cl, "demo_skill");
        assertThat(md).isNotNull().contains("Demo Skill");

        Map<String, Object> entry = AippSkillPackages.buildIndexEntry("demo_skill", md, "demo-app");
        assertThat(entry.get("name")).isEqualTo("demo_skill");
        assertThat(entry.get("description").toString()).contains("Use when");
        assertThat(entry.get("level")).isEqualTo("widget");
        assertThat(entry.get("owner_widget")).isEqualTo("demo_widget");
        @SuppressWarnings("unchecked")
        List<String> tools = (List<String>) entry.get("allowed_tools");
        assertThat(tools).containsExactly("demo_tool");

        String promoted = """
                ---
                name: promoted_skill
                description: Draw diagrams.
                router_promoted: true
                router_promoted_summary: Prefer this for process drawings.
                ---
                # Promoted Skill
                """;
        Map<String, Object> promotedEntry =
                AippSkillPackages.buildIndexEntry("promoted_skill", promoted, "demo-app");
        assertThat(promotedEntry.get("router_promoted")).isEqualTo(true);
        assertThat(promotedEntry.get("router_promoted_summary"))
                .isEqualTo("Prefer this for process drawings.");

        List<Map<String, Object>> files = AippSkillPackages.listPackageFiles(cl, "demo_skill");
        assertThat(files).isNotEmpty();
        assertThat(files.stream().anyMatch(f -> "SKILL.md".equals(f.get("name")))).isTrue();
    }
}
