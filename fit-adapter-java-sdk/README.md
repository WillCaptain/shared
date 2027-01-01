# FIT Adapter Java SDK (`fit-adapter-java-sdk`)

Reusable Java hot-pluggable adapter SDK built on our forked `WillCaptain/fit-framework` (`3.7.0-SNAPSHOT`), shared by `entitir-server` (VirtualSetInterpreter plugins), `user-one` (organization / LDAP / WeCom / DingTalk / Feishu / Okta connectors), and future AIPPs.

## Maven Dependency

```xml
<dependency>
  <groupId>org.example</groupId>
  <artifactId>fit-adapter-java-sdk</artifactId>
  <version>1.0-SNAPSHOT</version>
</dependency>
```

### Resolving Forked FIT `3.7.0-SNAPSHOT` on a New Machine / CI

The forked FIT core JARs are published automatically to GitHub Packages (`https://maven.pkg.github.com/WillCaptain/fit-framework`) by `WillCaptain/fit-framework`'s `publish-fit-core-packages.yml` workflow. Add server credentials for `github-fit-framework` in `~/.m2/settings.xml` (using a token with `read:packages`, or `GITHUB_TOKEN` in Actions):

```xml
<server>
  <id>github-fit-framework</id>
  <username>YOUR_GITHUB_USERNAME</username>
  <password>${env.GITHUB_TOKEN}</password>
</server>
```

## Capabilities

- **`FitAdapterPluginManager<P>`**: Manages hot-upload, hot-reload, unload, disk persistence, automatic `FIT-INF/plugin.xml` + `application.yml` injection for plain client JARs, FIT `@Fitable` routing + `ServiceLoader` fallback, clean `PluginClassLoader` / JDBC driver disposal, and `PluginExecutionGuard` per-call timeouts.
- **`InProcessPluginCompiler`**: Compiles multi-file Java adapter workspaces in-process via `javac`, automatically extracts SPI JARs from Spring Boot executable fat JARs (`BOOT-INF/lib/`), and returns structured `file:line:column` diagnostics for UI & Once self-repair.
- **`AdapterSandboxDefaults`**: One-call helper to enable child-first third-party SDK isolation and Tier-1 bytecode/class-load sandboxing (`strict` / `db` / `off`) on `PluginCategory.USER` plugins while keeping host SPI contracts parent-first.

## Quick Start (Spring Boot Host)

```java
// Before SpringApplication.run(...)
AdapterSandboxDefaults.applySystemDefaultsIfUnset(
        AdapterSandboxDefaults.MODE_STRICT,
        true,
        List.of("org.twelve.userone.spi"));
```

```java
FitAdapterPluginManager<OrgDirectoryProvider> manager = new FitAdapterPluginManager<>(
        dataDir.resolve("plugins/org-connectors"),
        dataDir.resolve("plugins/.runtime"),
        fitRuntime,
        brokerClient,
        OrgDirectoryProvider.class,
        OrgDirectoryProvider.FIT_GENERICABLE_ID,
        "org.twelve.userone.plugin",
        OrgDirectoryProvider::kind,
        changedIds -> evictOrgCaches(changedIds),
        Duration.ofSeconds(15));
```

## Exposing a Host SPI Module to Plugins

Any module that defines a `@Genericable` SPI interface implemented by FIT plugins (such as `entitir/ontology` or a `user-one` SPI module) must include `src/main/resources/FIT-INF/metadata.xml` so FIT's `SharedClassLoader` shares the SPI contract with plugins in both IDE/test (`direct`) and Spring Boot fat-JAR (`aggregated`) modes:

```xml
<?xml version="1.0" encoding="UTF-8"?>
<metadata>
    <aggregated><shared>true</shared></aggregated>
    <direct><shared>true</shared></direct>
</metadata>
```
