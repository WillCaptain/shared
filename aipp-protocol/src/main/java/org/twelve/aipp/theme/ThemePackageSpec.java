package org.twelve.aipp.theme;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Executable contract for the declarative {@code .ones-theme} package format.
 *
 * <p>The validator treats all packages as untrusted. It validates ZIP metadata,
 * inventory, integrity, typed theme documents, and bounded animation IR. It
 * deliberately does not decode raster images; the Host must dimension-check and
 * re-encode them before installation.
 */
public final class ThemePackageSpec {
    public static final int MAX_RUNTIME_BACKGROUND_BYTES = 500 * 1024;

    public static final int SCHEMA_VERSION = 1;
    public static final String MIME_TYPE = "application/vnd.ones.theme+zip";

    private static final Pattern PACKAGE_ID = Pattern.compile(
            "[a-z0-9](?:[a-z0-9-]{0,62}[a-z0-9])?"
                    + "(?:\\.[a-z0-9](?:[a-z0-9-]{0,62}[a-z0-9])?){1,7}");
    private static final Pattern PUBLISHER_ID =
            Pattern.compile("[a-z0-9](?:[a-z0-9-]{0,62}[a-z0-9])?");
    private static final Pattern SEMVER = Pattern.compile(
            "(?:0|[1-9]\\d*)\\.(?:0|[1-9]\\d*)\\.(?:0|[1-9]\\d*)"
                    + "(?:-[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?"
                    + "(?:\\+[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?");
    private static final Pattern LOCALE =
            Pattern.compile("[a-z]{2,3}(?:-[a-z0-9]{2,8})*");
    private static final Pattern ID =
            Pattern.compile("[a-z0-9](?:[a-z0-9_-]{0,62}[a-z0-9])?");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern HEX_COLOR =
            Pattern.compile("#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})");
    private static final Pattern RGB_COLOR =
            Pattern.compile("rgba?\\(([^)]*)\\)", Pattern.CASE_INSENSITIVE);

    private static final Set<String> MANIFEST_FIELDS = Set.of(
            "schema_version", "package_id", "version", "name", "description",
            "publisher", "presentation", "min_host_version", "components", "capabilities",
            "license", "integrity");
    private static final Set<String> REQUIRED_MANIFEST_FIELDS = Set.of(
            "schema_version", "package_id", "version", "name", "description",
            "publisher", "min_host_version", "components", "capabilities",
            "license", "integrity");
    private static final Set<String> REQUIRED_COMPONENT_FIELDS = Set.of(
            "tokens", "shell", "background", "animation", "animation_fallback", "icon");
    private static final Set<String> COMPONENT_FIELDS = Set.of(
            "tokens", "shell", "style", "background", "animation", "animation_fallback", "icon", "effects");
    private static final Set<String> COLOR_FIELDS = Set.of(
            "bg", "surface", "surface2", "surface3", "text", "textDim", "textMuted",
            "border", "border2", "accent", "accentHover", "accentGlow", "active",
            "danger", "success", "warning", "info");
    private static final Set<String> TOKEN_FIELDS = Set.of(
            "schema_version", "bg", "surface", "surface2", "assistantSurface", "surface3", "text",
            "textDim", "textMuted", "border", "border2", "accent", "accentHover",
            "accentGlow", "active", "danger", "success", "warning", "info", "font",
            "fontMono", "fontSize", "fontSizeSm", "fontSizeLg", "radius", "radiusSm",
            "radiusLg", "radiusPill");
    private static final Set<String> REQUIRED_TOKEN_FIELDS = Set.of(
            "schema_version", "bg", "surface", "surface2", "surface3", "text",
            "textDim", "textMuted", "border", "border2", "accent", "accentHover",
            "accentGlow", "active", "danger", "success", "warning", "info", "font",
            "fontMono", "fontSize", "fontSizeSm", "fontSizeLg", "radius", "radiusSm",
            "radiusLg", "radiusPill");
    private static final Set<String> GLOWS = Set.of("off", "soft", "vivid");
    private static final Set<String> MOTIONS = Set.of("full", "reduced", "off");
    private static final Set<String> BLENDS =
            Set.of("source-over", "lighter", "screen", "multiply");
    private static final Set<String> NODE_TYPES = Set.of(
            "gradient", "particle_emitter", "sprite_emitter", "starfield",
            "scan_lines", "path", "trail", "glow", "transform", "blend",
            "pointer_field", "pointer_swirl", "pulse_rings", "magic_mist",
            "rune_orbit", "light_ribbon", "petal_drift", "aurora_drift", "scan_field", "paired_eyes",
            "sprite_overlay", "local_time_curve");
    private static final Set<String> IMAGE_EXTENSIONS =
            Set.of(".png", ".jpg", ".jpeg", ".webp");
    private static final Set<String> FORBIDDEN_EXTENSIONS = Set.of(
            ".js", ".mjs", ".cjs", ".html", ".htm", ".svg", ".wasm",
            ".class", ".jar", ".exe", ".dll", ".dylib", ".so", ".sh", ".bat",
            ".cmd", ".ps1", ".zip", ".rar", ".7z", ".tar", ".gz", ".bz2",
            ".xz", ".mp3", ".wav", ".ogg", ".mp4", ".webm", ".mov", ".avi",
            ".woff", ".woff2", ".ttf", ".otf");

    private final Limits limits;
    private final ObjectMapper json;

    public ThemePackageSpec() {
        this(Limits.defaults());
    }

    public ThemePackageSpec(Limits limits) {
        this.limits = limits == null ? Limits.defaults() : limits;
        JsonFactory factory = JsonFactory.builder()
                .streamReadConstraints(StreamReadConstraints.builder()
                        .maxNestingDepth(this.limits.maxJsonDepth())
                        .maxStringLength(this.limits.maxJsonBytes())
                        .build())
                .build();
        this.json = new ObjectMapper(factory);
    }

    public Limits limits() {
        return limits;
    }

    public void assertValidManifest(JsonNode root) {
        requireObject(root, "manifest");
        requireAllowedAndRequiredFields(
                root, MANIFEST_FIELDS, REQUIRED_MANIFEST_FIELDS, "manifest");
        requireVersion(root, "manifest");
        String packageId = requireText(root, "package_id", "manifest");
        require(PACKAGE_ID.matcher(packageId).matches(), "manifest.package_id is invalid");
        requireSemver(root, "version", "manifest");
        requireLocalizedString(root.get("name"), "manifest.name");
        requireLocalizedString(root.get("description"), "manifest.description");

        JsonNode publisher = requireObject(root.get("publisher"), "manifest.publisher");
        requireExactFields(publisher, Set.of("id", "display_name"), "manifest.publisher");
        require(PUBLISHER_ID.matcher(requireText(publisher, "id", "manifest.publisher")).matches(),
                "manifest.publisher.id is invalid");
        requireText(publisher, "display_name", "manifest.publisher");
        if (root.has("presentation")) {
            JsonNode presentation = requireObject(root.get("presentation"), "manifest.presentation");
            requireAllowedAndRequiredFields(
                    presentation, Set.of("group", "order", "default", "pair_package_id"), Set.of("group", "order"),
                    "manifest.presentation");
            String group = requireText(presentation, "group", "manifest.presentation");
            require(Set.of("light", "dark", "featured").contains(group),
                    "manifest.presentation.group is invalid");
            requireIntRange(presentation, "order", 0, 9999, "manifest.presentation");
            if (presentation.has("default")) {
                requireBoolean(presentation, "default", "manifest.presentation");
            }
            if (presentation.hasNonNull("pair_package_id")) {
                String pairId = requireText(presentation, "pair_package_id", "manifest.presentation");
                require(PACKAGE_ID.matcher(pairId).matches(),
                        "manifest.presentation.pair_package_id is invalid");
            }
        }
        requireSemver(root, "min_host_version", "manifest");

        JsonNode components = requireObject(root.get("components"), "manifest.components");
        requireAllowedAndRequiredFields(
                components, COMPONENT_FIELDS, REQUIRED_COMPONENT_FIELDS, "manifest.components");
        requirePath(components, "tokens", false);
        requirePath(components, "shell", false);
        if (components.has("style")) requirePath(components, "style", true);
        requirePath(components, "background", true);
        requirePath(components, "animation", false);
        requirePath(components, "animation_fallback", false);
        requirePath(components, "icon", true);
        if (components.has("effects")) requirePath(components, "effects", true);
        require("theme/tokens.json".equals(components.path("tokens").asText()),
                "components.tokens must be theme/tokens.json");
        require("theme/shell.json".equals(components.path("shell").asText()),
                "components.shell must be theme/shell.json");
        if (components.hasNonNull("style")) {
            require("theme/style.css".equals(components.path("style").asText()),
                    "components.style must be theme/style.css");
        }
        require("animation/program.json".equals(components.path("animation").asText()),
                "components.animation must be animation/program.json");
        require("animation/fallback.json".equals(components.path("animation_fallback").asText()),
                "components.animation_fallback must be animation/fallback.json");
        if (!components.path("background").isNull()) {
            requireImagePath(components.path("background").asText(), "components.background");
            require(components.path("background").asText().startsWith("background/"),
                    "components.background must be under background/");
        }
        if (!components.path("icon").isNull()) {
            requireImagePath(components.path("icon").asText(), "components.icon");
            require(components.path("icon").asText().startsWith("icon/"),
                    "components.icon must be under icon/");
        }
        if (components.hasNonNull("effects")) {
            require("theme/effects.css".equals(components.path("effects").asText()),
                    "components.effects must be theme/effects.css");
        }

        JsonNode capabilities = requireObject(root.get("capabilities"), "manifest.capabilities");
        requireExactFields(capabilities,
                Set.of("pointer", "local_time", "reduced_motion"), "manifest.capabilities");
        requireBoolean(capabilities, "pointer", "manifest.capabilities");
        requireBoolean(capabilities, "local_time", "manifest.capabilities");
        requireBoolean(capabilities, "reduced_motion", "manifest.capabilities");
        require(capabilities.path("reduced_motion").asBoolean(),
                "manifest.capabilities.reduced_motion must be true in schema v1");

        String license = requirePath(root, "license", false);
        require("LICENSE.txt".equals(license), "manifest.license must be LICENSE.txt");
        String integrity = requirePath(root, "integrity", false);
        require("integrity.json".equals(integrity),
                "manifest.integrity must be integrity.json");
    }

    public void assertValidTokens(JsonNode root) {
        requireObject(root, "tokens");
        requireAllowedAndRequiredFields(root, TOKEN_FIELDS, REQUIRED_TOKEN_FIELDS, "tokens");
        requireVersion(root, "tokens");
        for (String field : COLOR_FIELDS) {
            String value = requireText(root, field, "tokens");
            require(isColor(value), "tokens." + field + " must be a strict color");
        }
        if (root.has("assistantSurface")) {
            require(isColor(requireText(root, "assistantSurface", "tokens")),
                    "tokens.assistantSurface must be a strict color");
        }
        require("system-sans".equals(requireText(root, "font", "tokens")),
                "tokens.font must be system-sans");
        require("system-mono".equals(requireText(root, "fontMono", "tokens")),
                "tokens.fontMono must be system-mono");
        requireIntRange(root, "fontSize", 11, 18, "tokens");
        requireIntRange(root, "fontSizeSm", 9, 16, "tokens");
        requireIntRange(root, "fontSizeLg", 12, 24, "tokens");
        requireIntRange(root, "radius", 0, 32, "tokens");
        requireIntRange(root, "radiusSm", 0, 32, "tokens");
        requireIntRange(root, "radiusLg", 0, 32, "tokens");
        requireIntRange(root, "radiusPill", 32, 999, "tokens");
    }

    public void assertValidShell(JsonNode root, JsonNode manifest) {
        requireObject(root, "shell");
        requireAllowedAndRequiredFields(root,
                Set.of("schema_version", "dark_mode", "atmosphere", "fx", "chrome", "background", "icon"),
                Set.of("schema_version", "dark_mode", "atmosphere", "fx", "background", "icon"),
                "shell");
        requireVersion(root, "shell");
        requireBoolean(root, "dark_mode", "shell");
        require(requireText(root, "atmosphere", "shell").matches("(?:none|[a-z0-9](?:[a-z0-9-]{0,62}[a-z0-9])?)"),
                "shell.atmosphere is invalid");

        JsonNode fx = requireObject(root.get("fx"), "shell.fx");
        requireExactFields(fx, Set.of("glow", "motion"), "shell.fx");
        require(GLOWS.contains(requireText(fx, "glow", "shell.fx")), "shell.fx.glow is invalid");
        require(MOTIONS.contains(requireText(fx, "motion", "shell.fx")), "shell.fx.motion is invalid");

        if (root.has("chrome")) {
            JsonNode chrome = requireObject(root.get("chrome"), "shell.chrome");
            String mode = requireText(chrome, "mode", "shell.chrome");
            if ("none".equals(mode)) {
                requireExactFields(chrome, Set.of("mode"), "shell.chrome");
            } else {
                require("luminous-lines".equals(mode),
                        "shell.chrome.mode must be none or luminous-lines");
                requireExactFields(chrome,
                        Set.of("mode", "line", "line_alt", "glow", "glow_alt"),
                        "shell.chrome");
                for (String field : Set.of("line", "line_alt", "glow", "glow_alt")) {
                    requireColor(chrome, field, "shell.chrome");
                }
            }
        }

        JsonNode background = requireObject(root.get("background"), "shell.background");
        String backgroundKind = requireText(background, "kind", "shell.background");
        if ("none".equals(backgroundKind)) {
            requireExactFields(background, Set.of("kind"), "shell.background");
        } else {
            require("asset".equals(backgroundKind), "shell.background.kind must be none or asset");
            requireAllowedAndRequiredFields(background,
                    Set.of("kind", "opacity", "overlay", "focal_x", "focal_y", "narrow_focal_x"),
                    Set.of("kind", "opacity", "overlay", "focal_x", "focal_y"),
                    "shell.background");
            requireNumberRange(background, "opacity", 0, 1, "shell.background");
            requireNumberRange(background, "overlay", 0, 1, "shell.background");
            requireNumberRange(background, "focal_x", 0, 1, "shell.background");
            requireNumberRange(background, "focal_y", 0, 1, "shell.background");
            if (background.hasNonNull("narrow_focal_x")) {
                requireNumberRange(background, "narrow_focal_x", 0, 1, "shell.background");
            }
        }

        JsonNode icon = requireObject(root.get("icon"), "shell.icon");
        requireExactFields(icon, Set.of("kind"), "shell.icon");
        String iconKind = requireText(icon, "kind", "shell.icon");
        require(Set.of("host_default", "asset").contains(iconKind),
                "shell.icon.kind must be host_default or asset");

        if (manifest != null) {
            assertValidManifest(manifest);
            JsonNode components = manifest.path("components");
            boolean hasBackground = components.hasNonNull("background");
            boolean hasIcon = components.hasNonNull("icon");
            require(hasBackground == "asset".equals(backgroundKind),
                    "manifest background component must agree with shell.background.kind");
            require(hasIcon == "asset".equals(iconKind),
                    "manifest icon component must agree with shell.icon.kind");
        }
    }

    public void assertValidAnimation(JsonNode root, boolean fallback) {
        requireObject(root, fallback ? "animation fallback" : "animation");
        requireExactFields(root,
                Set.of("schema_version", "fps", "max_particles", "layers"),
                fallback ? "animation fallback" : "animation");
        requireVersion(root, "animation");
        requireIntRange(root, "fps", 1, 60, "animation");
        int maxParticles = requireIntRange(root, "max_particles", 0,
                fallback ? Math.min(120, limits.maxParticles()) : limits.maxParticles(),
                "animation");
        JsonNode layers = root.get("layers");
        require(layers != null && layers.isArray(), "animation.layers must be an array");
        require(layers.size() <= limits.maxAnimationLayers(), "animation layer limit exceeded");

        Set<String> ids = new HashSet<>();
        int nodeCount = 0;
        int declaredParticles = 0;
        for (JsonNode layer : layers) {
            requireObject(layer, "animation layer");
            requireExactFields(layer, Set.of("id", "blend", "opacity", "nodes"),
                    "animation layer");
            requireId(requireText(layer, "id", "animation layer"), "animation layer id");
            require(BLENDS.contains(requireText(layer, "blend", "animation layer")),
                    "animation layer blend is invalid");
            requireNumberRange(layer, "opacity", 0, 1, "animation layer");
            JsonNode nodes = layer.get("nodes");
            require(nodes != null && nodes.isArray(), "animation layer.nodes must be an array");
            for (JsonNode node : nodes) {
                nodeCount++;
                require(nodeCount <= limits.maxAnimationNodes(), "animation node limit exceeded");
                declaredParticles += validateNode(node, fallback, ids);
            }
        }
        require(declaredParticles <= maxParticles,
                "animation particle declarations exceed max_particles");
    }

    /**
     * Validates a complete ZIP package. The input is consumed but never written
     * to disk or exposed as a static resource.
     */
    public void assertValidPackage(InputStream input) throws IOException {
        readValidatedPackage(input);
    }

    /**
     * Validates and reads a complete package for trusted Host-side projection.
     * Returned JSON trees and byte arrays are defensive copies; callers never
     * receive the validator's mutable working inventory.
     */
    public ValidatedPackage readValidatedPackage(InputStream input) throws IOException {
        require(input != null, "package input is required");
        byte[] archive = readBounded(input, limits.maxCompressedBytes(), "compressed package");
        List<CentralEntry> central = parseCentralDirectory(archive);
        Map<String, byte[]> files = readZipEntries(archive, central);

        JsonNode manifest = parseJson(requiredFile(files, "manifest.json"), "manifest.json");
        assertValidManifest(manifest);
        JsonNode components = manifest.path("components");
        JsonNode tokens = parseJson(requiredComponent(files, components, "tokens"),
                components.path("tokens").asText());
        JsonNode shell = parseJson(requiredComponent(files, components, "shell"),
                components.path("shell").asText());
        JsonNode program = parseJson(requiredComponent(files, components, "animation"),
                components.path("animation").asText());
        JsonNode fallback = parseJson(requiredComponent(files, components, "animation_fallback"),
                components.path("animation_fallback").asText());

        assertValidTokens(tokens);
        assertValidShell(shell, manifest);
        assertValidAnimation(program, false);
        assertValidAnimation(fallback, true);
        assertAnimationAssetsPresent(program, files);
        assertAnimationAssetsPresent(fallback, files);
        assertCapabilitiesMatch(manifest.path("capabilities"), program);

        if (components.hasNonNull("effects")) {
            assertValidEffectsCss(requiredFile(files, components.path("effects").asText()));
        }
        if (components.hasNonNull("style")) {
            assertValidThemeCss(requiredFile(files, components.path("style").asText()));
        }

        requireComponentPresence(files, components, "background");
        requireComponentPresence(files, components, "icon");
        if (components.hasNonNull("background")) {
            String backgroundPath = components.path("background").asText();
            require(requiredFile(files, backgroundPath).length <= MAX_RUNTIME_BACKGROUND_BYTES,
                    "runtime background must not exceed 500 KiB");
        }
        requiredFile(files, manifest.path("license").asText());
        JsonNode integrity = parseJson(requiredFile(files, "integrity.json"), "integrity.json");
        assertValidIntegrity(integrity, files);

        byte[] signature = files.get("signature.ed25519");
        if (signature != null) {
            require(signature.length == 64, "signature.ed25519 must contain exactly 64 bytes");
        }
        return new ValidatedPackage(manifest, tokens, shell, program, fallback, files);
    }

    private static void assertAnimationAssetsPresent(JsonNode animation, Map<String, byte[]> files) {
        for (JsonNode layer : animation.path("layers")) {
            for (JsonNode node : layer.path("nodes")) {
                if (!Set.of("sprite_emitter", "sprite_overlay").contains(node.path("type").asText())) {
                    continue;
                }
                String asset = node.path("params").path("asset").asText();
                require(files.containsKey(asset), "animation sprite asset is missing: " + asset);
            }
        }
    }

    /**
     * Validates optional visual-effect CSS. The CSS is never projected into the
     * Host document; it runs in a scriptless, opaque-origin iframe with a
     * network-denying CSP. These checks additionally prevent markup breakout,
     * network references, legacy executable CSS, and escape-based obfuscation.
     */
    public void assertValidEffectsCss(byte[] content) {
        require(content != null && content.length > 0, "theme effects CSS is empty");
        require(content.length <= 65_536, "theme effects CSS byte limit exceeded");
        String css = decodeUtf8Content(content, "theme effects CSS");
        String lower = css.toLowerCase(Locale.ROOT);
        require(css.indexOf('<') < 0 && css.indexOf('>') < 0,
                "markup characters are forbidden in theme effects CSS");
        require(css.indexOf('\\') < 0,
                "escape sequences are forbidden in theme effects CSS");
        require(!lower.matches("(?s).*@\\s*import\\b.*"),
                "CSS imports are forbidden in theme effects CSS");
        require(!lower.matches("(?s).*url\\s*\\(.*"),
                "CSS URLs are forbidden in theme effects CSS");
        require(!lower.matches("(?s).*(?:expression|-moz-binding|behavior)\\s*:?.*"),
                "executable CSS constructs are forbidden");
        require(!lower.contains("javascript:"), "javascript URLs are forbidden in CSS");
        int depth = 0;
        for (int index = 0; index < css.length(); index++) {
            char value = css.charAt(index);
            require(value == '\n' || value == '\r' || value == '\t' || value >= 0x20,
                    "control characters are forbidden in theme effects CSS");
            if (value == '{') depth++;
            if (value == '}') depth--;
            require(depth >= 0 && depth <= 32, "invalid CSS block nesting");
        }
        require(depth == 0, "unbalanced CSS blocks");
    }

    /** Validates Host CSS that is scoped by the runtime through the :theme placeholder. */
    public void assertValidThemeCss(byte[] content) {
        assertValidEffectsCss(content);
        String css = decodeUtf8Content(content, "theme style CSS")
                .replaceAll("(?s)/\\*.*?\\*/", "").trim();
        require(css.indexOf('@') < 0, "at-rules are forbidden in theme style CSS");
        int offset = 0;
        while (offset < css.length()) {
            int open = css.indexOf('{', offset);
            require(open >= 0, "invalid theme style CSS rule");
            String selectors = css.substring(offset, open).trim();
            require(!selectors.isEmpty(), "empty theme style CSS selector");
            for (String selector : selectors.split(",")) {
                require(selector.trim().matches("^:theme(?:$|[\\s.#:\\[].*)"),
                        "theme style selectors must begin with :theme");
            }
            int close = css.indexOf('}', open + 1);
            require(close >= 0, "unclosed theme style CSS rule");
            require(css.substring(open + 1, close).indexOf('{') < 0,
                    "nested theme style CSS rules are forbidden");
            offset = close + 1;
            while (offset < css.length() && Character.isWhitespace(css.charAt(offset))) offset++;
        }
    }

    public void assertValidIntegrity(JsonNode root, Map<String, byte[]> files) {
        requireObject(root, "integrity");
        requireExactFields(root, Set.of("schema_version", "algorithm", "files"), "integrity");
        requireVersion(root, "integrity");
        require("sha256".equals(requireText(root, "algorithm", "integrity")),
                "integrity.algorithm must be sha256");
        JsonNode listed = requireObject(root.get("files"), "integrity.files");

        Set<String> expected = new HashSet<>(files.keySet());
        expected.remove("integrity.json");
        expected.remove("signature.ed25519");
        Set<String> actual = new HashSet<>();
        listed.fields().forEachRemaining(entry -> {
            String path = entry.getKey();
            requireSafePath(path);
            JsonNode metadata = requireObject(entry.getValue(), "integrity.files." + path);
            requireExactFields(metadata, Set.of("sha256", "size"),
                    "integrity.files." + path);
            String hash = requireText(metadata, "sha256", "integrity.files." + path);
            require(SHA256.matcher(hash).matches(),
                    "integrity hash must be 64 lowercase hexadecimal characters: " + path);
            require(metadata.path("size").canConvertToLong() && metadata.path("size").asLong() >= 0,
                    "integrity size must be a non-negative integer: " + path);
            byte[] content = files.get(path);
            require(content != null, "integrity lists missing file: " + path);
            require(content.length == metadata.path("size").asLong(),
                    "integrity size mismatch: " + path);
            require(hash.equals(sha256(content)), "integrity hash mismatch: " + path);
            require(actual.add(path), "duplicate integrity path: " + path);
        });
        require(actual.equals(expected),
                "integrity inventory must list every regular file except integrity/signature");
    }

    private int validateNode(JsonNode node, boolean fallback, Set<String> ids) {
        requireObject(node, "animation node");
        requireExactFields(node, Set.of("id", "type", "params"), "animation node");
        String id = requireText(node, "id", "animation node");
        requireId(id, "animation node id");
        require(ids.add(id), "duplicate animation node id: " + id);
        String type = requireText(node, "type", "animation node");
        require(NODE_TYPES.contains(type), "unsupported animation node type: " + type);
        require(!(fallback && Set.of("pointer_field", "pointer_swirl", "cyber_cursor", "sprite_emitter").contains(type)),
                "animation fallback cannot contain " + type);
        JsonNode params = requireObject(node.get("params"), "animation node.params");

        return switch (type) {
            case "gradient" -> {
                requireExactFields(params,
                        Set.of("kind", "colors", "stops", "x0", "y0", "x1", "y1", "radius"),
                        "gradient params");
                require(Set.of("linear", "radial").contains(requireText(params, "kind", "gradient")),
                        "gradient kind is invalid");
                JsonNode colors = requireArray(params, "colors", "gradient");
                require(colors.size() >= 2 && colors.size() <= 8,
                        "gradient colors must contain 2 through 8 colors");
                colors.forEach(color -> require(color.isTextual() && isColor(color.asText()),
                        "gradient color is invalid"));
                JsonNode stops = requireArray(params, "stops", "gradient");
                require(stops.size() == colors.size(), "gradient stops must match colors");
                double last = -1;
                for (JsonNode stop : stops) {
                    require(stop.isNumber() && finite(stop.asDouble())
                                    && stop.asDouble() >= 0 && stop.asDouble() <= 1,
                            "gradient stop must be between 0 and 1");
                    require(stop.asDouble() >= last, "gradient stops must be ordered");
                    last = stop.asDouble();
                }
                for (String field : List.of("x0", "y0", "x1", "y1", "radius")) {
                    requireNumberRange(params, field, -2, 2, "gradient");
                }
                yield 0;
            }
            case "particle_emitter" -> validateParticleEmitter(params, false);
            case "sprite_emitter" -> validateParticleEmitter(params, true);
            case "petal_drift" -> {
                requireExactFields(params, Set.of(
                        "count", "colors", "width_min", "width_max", "height_min", "height_max",
                        "fall_speed_min", "fall_speed_max", "horizontal_drift", "sway",
                        "sway_rate", "spin", "opacity_min", "opacity_max"),
                        "petal_drift params");
                int count = requireIntRange(params, "count", 0, limits.maxParticles(), "petal_drift");
                JsonNode colors = requireArray(params, "colors", "petal_drift");
                require(colors.size() >= 1 && colors.size() <= 8,
                        "petal_drift colors must contain 1 through 8 colors");
                colors.forEach(color -> require(color.isTextual() && isColor(color.asText()),
                        "petal_drift color is invalid"));
                requireOrderedRange(params, "width_min", "width_max", 0.1, 256, "petal_drift");
                requireOrderedRange(params, "height_min", "height_max", 0.1, 256, "petal_drift");
                requireOrderedRange(params, "fall_speed_min", "fall_speed_max", 0, 20, "petal_drift");
                requireNumberRange(params, "horizontal_drift", 0, 20, "petal_drift");
                requireNumberRange(params, "sway", 0, 20, "petal_drift");
                requireNumberRange(params, "sway_rate", 0, 1, "petal_drift");
                requireNumberRange(params, "spin", 0, 1, "petal_drift");
                requireOrderedRange(params, "opacity_min", "opacity_max", 0, 1, "petal_drift");
                yield count;
            }
            case "aurora_drift" -> {
                requireExactFields(params, Set.of("bands", "intensity"), "aurora_drift params");
                JsonNode bands = requireArray(params, "bands", "aurora_drift");
                require(bands.size() >= 1 && bands.size() <= 8,
                        "aurora_drift bands must contain 1 through 8 entries");
                for (JsonNode band : bands) {
                    requireObject(band, "aurora_drift band");
                    requireExactFields(band, Set.of("y", "amplitude", "speed", "hue"),
                            "aurora_drift band");
                    requireNumberRange(band, "y", 0, 1, "aurora_drift band");
                    requireNumberRange(band, "amplitude", 0, 1, "aurora_drift band");
                    requireNumberRange(band, "speed", -1, 1, "aurora_drift band");
                    requireNumberRange(band, "hue", 0, 360, "aurora_drift band");
                }
                requireNumberRange(params, "intensity", 0, 1, "aurora_drift");
                yield 0;
            }
            case "scan_field" -> {
                requireExactFields(params, Set.of(
                        "gap", "speed", "line_color", "dark_line_color", "beam_color", "glitch_color"),
                        "scan_field params");
                requireNumberRange(params, "gap", 2, 40, "scan_field");
                requireNumberRange(params, "speed", -1, 1, "scan_field");
                for (String field : Set.of("line_color", "dark_line_color", "beam_color", "glitch_color")) {
                    requireColor(params, field, "scan_field");
                }
                yield 0;
            }
            case "paired_eyes" -> {
                requireExactFields(params, Set.of(
                        "clusters", "color", "color_alt", "glow_color", "follow_pointer",
                        "tracking_x", "tracking_y"), "paired_eyes params");
                JsonNode clusters = requireArray(params, "clusters", "paired_eyes");
                require(clusters.size() >= 1 && clusters.size() <= 24,
                        "paired_eyes clusters must contain 1 through 24 entries");
                for (JsonNode cluster : clusters) {
                    require(cluster.isArray() && cluster.size() == 2,
                            "paired_eyes cluster must contain x and y");
                    require(cluster.get(0).isNumber() && cluster.get(0).asDouble() >= 0
                                    && cluster.get(0).asDouble() <= 1
                                    && cluster.get(1).isNumber() && cluster.get(1).asDouble() >= 0
                                    && cluster.get(1).asDouble() <= 1,
                            "paired_eyes cluster coordinates are invalid");
                }
                requireColor(params, "color", "paired_eyes");
                requireColor(params, "color_alt", "paired_eyes");
                requireColor(params, "glow_color", "paired_eyes");
                require(params.path("follow_pointer").isBoolean(),
                        "paired_eyes follow_pointer must be boolean");
                requireNumberRange(params, "tracking_x", 0, 18, "paired_eyes");
                requireNumberRange(params, "tracking_y", 0, 14, "paired_eyes");
                yield 0;
            }
            case "sprite_overlay" -> {
                Set<String> required = Set.of(
                        "asset", "x", "y", "width_min", "width_vw", "width_max",
                        "opacity", "blend", "rotation_seconds");
                Set<String> allowed = new HashSet<>(required);
                allowed.addAll(Set.of(
                        "origin_x", "origin_y", "wind_seconds", "wind_angle", "wind_skew",
                        "drift_seconds", "breathe", "rotation_amplitude", "sway_x", "sway_y"));
                requireAllowedAndRequiredFields(params, allowed, required, "sprite_overlay params");
                String asset = requireText(params, "asset", "sprite_overlay");
                requireImagePath(asset, "sprite_overlay asset");
                require(asset.startsWith("animation/assets/"),
                        "sprite_overlay asset must be under animation/assets/");
                requireNumberRange(params, "x", 0, 1, "sprite_overlay");
                requireNumberRange(params, "y", 0, 1, "sprite_overlay");
                requireNumberRange(params, "width_min", 1, 2048, "sprite_overlay");
                requireNumberRange(params, "width_vw", 0, 100, "sprite_overlay");
                requireNumberRange(params, "width_max", 1, 2048, "sprite_overlay");
                require(params.path("width_min").asDouble() <= params.path("width_max").asDouble(),
                        "sprite_overlay width range is invalid");
                requireNumberRange(params, "opacity", 0, 1, "sprite_overlay");
                require(Set.of("source-over", "screen", "multiply").contains(
                                requireText(params, "blend", "sprite_overlay")),
                        "sprite_overlay blend is invalid");
                requireNumberRange(params, "rotation_seconds", 0, 600, "sprite_overlay");
                if (params.has("drift_seconds")) {
                    requireNumberRange(params, "drift_seconds", 2, 600, "sprite_overlay");
                    requireNumberRange(params, "breathe", 0, 0.2, "sprite_overlay");
                    requireNumberRange(params, "rotation_amplitude", -0.2, 0.2, "sprite_overlay");
                    requireNumberRange(params, "sway_x", -64, 64, "sprite_overlay");
                    requireNumberRange(params, "sway_y", -64, 64, "sprite_overlay");
                }
                if (params.has("origin_x")) {
                    requireNumberRange(params, "origin_x", 0, 1, "sprite_overlay");
                }
                if (params.has("origin_y")) {
                    requireNumberRange(params, "origin_y", 0, 1, "sprite_overlay");
                }
                if (params.has("wind_seconds")) {
                    require(params.has("origin_x") && params.has("origin_y")
                                    && params.has("wind_angle") && params.has("wind_skew"),
                            "sprite_overlay wind requires origin_x, origin_y, wind_angle, and wind_skew");
                    requireNumberRange(params, "wind_seconds", 2, 600, "sprite_overlay");
                    requireNumberRange(params, "wind_angle", 0, 6, "sprite_overlay");
                    requireNumberRange(params, "wind_skew", 0, 8, "sprite_overlay");
                } else {
                    require(!params.has("wind_angle") && !params.has("wind_skew"),
                            "sprite_overlay wind parameters require wind_seconds");
                }
                yield 0;
            }
            case "starfield" -> {
                requireExactFields(params,
                        Set.of("count", "speed", "size_min", "size_max", "color", "twinkle"),
                        "starfield params");
                int count = requireIntRange(params, "count", 0, limits.maxParticles(), "starfield");
                requireNumberRange(params, "speed", 0, 200, "starfield");
                requireOrderedRange(params, "size_min", "size_max", 0.1, 64, "starfield");
                requireColor(params, "color", "starfield");
                requireNumberRange(params, "twinkle", 0, 1, "starfield");
                yield count;
            }
            case "scan_lines" -> {
                requireExactFields(params,
                        Set.of("spacing", "speed", "width", "color", "glitch"),
                        "scan_lines params");
                requireNumberRange(params, "spacing", 1, 128, "scan_lines");
                requireNumberRange(params, "speed", -500, 500, "scan_lines");
                requireNumberRange(params, "width", 0.1, 32, "scan_lines");
                requireColor(params, "color", "scan_lines");
                requireNumberRange(params, "glitch", 0, 1, "scan_lines");
                yield 0;
            }
            case "path" -> {
                requireExactFields(params,
                        Set.of("points", "closed", "color", "width", "speed"), "path params");
                JsonNode points = requireArray(params, "points", "path");
                require(points.size() >= 2 && points.size() <= 128,
                        "path points must contain 2 through 128 entries");
                for (JsonNode point : points) {
                    require(point.isArray() && point.size() == 2
                                    && point.get(0).isNumber() && point.get(1).isNumber(),
                            "path point must be [x,y]");
                    require(finite(point.get(0).asDouble()) && finite(point.get(1).asDouble())
                                    && Math.abs(point.get(0).asDouble()) <= 2
                                    && Math.abs(point.get(1).asDouble()) <= 2,
                            "path point is out of range");
                }
                requireBoolean(params, "closed", "path");
                requireColor(params, "color", "path");
                requireNumberRange(params, "width", 0.1, 64, "path");
                requireNumberRange(params, "speed", -500, 500, "path");
                yield 0;
            }
            case "trail" -> {
                requireExactFields(params, Set.of("length", "width", "color", "fade"),
                        "trail params");
                requireIntRange(params, "length", 1, 256, "trail");
                requireNumberRange(params, "width", 0.1, 64, "trail");
                requireColor(params, "color", "trail");
                requireNumberRange(params, "fade", 0, 1, "trail");
                yield 0;
            }
            case "glow" -> {
                requireExactFields(params, Set.of("radius", "intensity", "color"), "glow params");
                requireNumberRange(params, "radius", 0, 512, "glow");
                requireNumberRange(params, "intensity", 0, 1, "glow");
                requireColor(params, "color", "glow");
                yield 0;
            }
            case "transform" -> {
                requireExactFields(params,
                        Set.of("translate_x", "translate_y", "rotation", "scale"),
                        "transform params");
                requireNumberRange(params, "translate_x", -2, 2, "transform");
                requireNumberRange(params, "translate_y", -2, 2, "transform");
                requireNumberRange(params, "rotation", -1000, 1000, "transform");
                requireNumberRange(params, "scale", 0, 16, "transform");
                yield 0;
            }
            case "blend" -> {
                requireExactFields(params, Set.of("mode", "opacity"), "blend params");
                require(BLENDS.contains(requireText(params, "mode", "blend")),
                        "blend mode is invalid");
                requireNumberRange(params, "opacity", 0, 1, "blend");
                yield 0;
            }
            case "pointer_field" -> {
                requireExactFields(params, Set.of("radius", "strength", "swirl"),
                        "pointer_field params");
                requireNumberRange(params, "radius", 0, 2, "pointer_field");
                requireNumberRange(params, "strength", -4, 4, "pointer_field");
                requireNumberRange(params, "swirl", -8, 8, "pointer_field");
                yield 0;
            }
            case "pointer_swirl" -> {
                requireExactFields(params, Set.of(
                        "radius", "arms", "turns", "speed", "width", "flatten",
                        "spark_count", "color", "color_alt", "intensity"),
                        "pointer_swirl params");
                requireNumberRange(params, "radius", 1, 512, "pointer_swirl");
                requireIntRange(params, "arms", 1, 8, "pointer_swirl");
                requireNumberRange(params, "turns", 0.1, 8, "pointer_swirl");
                requireNumberRange(params, "speed", -10, 10, "pointer_swirl");
                requireNumberRange(params, "width", 0.1, 16, "pointer_swirl");
                requireNumberRange(params, "flatten", 0.2, 2, "pointer_swirl");
                requireIntRange(params, "spark_count", 0, 128, "pointer_swirl");
                requireColor(params, "color", "pointer_swirl");
                requireColor(params, "color_alt", "pointer_swirl");
                requireNumberRange(params, "intensity", 0, 1, "pointer_swirl");
                yield 0;
            }
            case "pulse_rings" -> {
                requireExactFields(params, Set.of(
                        "x", "y", "radius_min", "radius_max", "count", "speed",
                        "flatten", "width", "blur", "color", "color_alt", "intensity"),
                        "pulse_rings params");
                requireNumberRange(params, "x", -2, 2, "pulse_rings");
                requireNumberRange(params, "y", -2, 2, "pulse_rings");
                requireOrderedRange(params, "radius_min", "radius_max", 1, 512, "pulse_rings");
                requireIntRange(params, "count", 1, 12, "pulse_rings");
                requireNumberRange(params, "speed", -4, 4, "pulse_rings");
                requireNumberRange(params, "flatten", 0.1, 2, "pulse_rings");
                requireNumberRange(params, "width", 0.1, 16, "pulse_rings");
                requireNumberRange(params, "blur", 0, 64, "pulse_rings");
                requireColor(params, "color", "pulse_rings");
                requireColor(params, "color_alt", "pulse_rings");
                requireNumberRange(params, "intensity", 0, 1, "pulse_rings");
                yield 0;
            }
            case "magic_mist" -> {
                requireExactFields(params, Set.of(
                        "x", "y", "radius", "orbit_radius", "blobs", "speed",
                        "blur", "color", "color_alt", "intensity"), "magic_mist params");
                requireNumberRange(params, "x", -2, 2, "magic_mist");
                requireNumberRange(params, "y", -2, 2, "magic_mist");
                requireNumberRange(params, "radius", 1, 512, "magic_mist");
                requireNumberRange(params, "orbit_radius", 0, 512, "magic_mist");
                requireIntRange(params, "blobs", 1, 16, "magic_mist");
                requireNumberRange(params, "speed", -4, 4, "magic_mist");
                requireNumberRange(params, "blur", 0, 128, "magic_mist");
                requireColor(params, "color", "magic_mist");
                requireColor(params, "color_alt", "magic_mist");
                requireNumberRange(params, "intensity", 0, 1, "magic_mist");
                yield 0;
            }
            case "rune_orbit" -> {
                requireExactFields(params, Set.of(
                        "x", "y", "radius_min", "radius_max", "rings", "glyphs",
                        "speed", "width", "flatten", "blur", "color", "color_alt", "intensity"),
                        "rune_orbit params");
                requireNumberRange(params, "x", -2, 2, "rune_orbit");
                requireNumberRange(params, "y", -2, 2, "rune_orbit");
                requireOrderedRange(params, "radius_min", "radius_max", 1, 512, "rune_orbit");
                requireIntRange(params, "rings", 1, 6, "rune_orbit");
                requireIntRange(params, "glyphs", 3, 128, "rune_orbit");
                requireNumberRange(params, "speed", -4, 4, "rune_orbit");
                requireNumberRange(params, "width", 0.1, 16, "rune_orbit");
                requireNumberRange(params, "flatten", 0.2, 2, "rune_orbit");
                requireNumberRange(params, "blur", 0, 32, "rune_orbit");
                requireColor(params, "color", "rune_orbit");
                requireColor(params, "color_alt", "rune_orbit");
                requireNumberRange(params, "intensity", 0, 1, "rune_orbit");
                yield 0;
            }
            case "light_ribbon" -> {
                requireExactFields(params, Set.of(
                        "y", "amplitude", "wavelength", "speed", "phase", "width",
                        "blur", "color", "intensity", "packet_count", "packet_size"),
                        "light_ribbon params");
                requireNumberRange(params, "y", -1, 2, "light_ribbon");
                requireNumberRange(params, "amplitude", 0, 1, "light_ribbon");
                requireNumberRange(params, "wavelength", 0.1, 4, "light_ribbon");
                requireNumberRange(params, "speed", -4, 4, "light_ribbon");
                requireNumberRange(params, "phase", -100, 100, "light_ribbon");
                requireNumberRange(params, "width", 0.1, 64, "light_ribbon");
                requireNumberRange(params, "blur", 0, 128, "light_ribbon");
                requireColor(params, "color", "light_ribbon");
                requireNumberRange(params, "intensity", 0, 1, "light_ribbon");
                requireIntRange(params, "packet_count", 0, 64, "light_ribbon");
                requireNumberRange(params, "packet_size", 0.5, 32, "light_ribbon");
                yield 0;
            }
            case "local_time_curve" -> {
                requireExactFields(params, Set.of("points"), "local_time_curve params");
                JsonNode points = requireArray(params, "points", "local_time_curve");
                require(points.size() >= 2 && points.size() <= 48,
                        "local_time_curve points must contain 2 through 48 entries");
                int lastMinute = -1;
                for (JsonNode point : points) {
                    require(point.isArray() && point.size() == 2
                                    && point.get(0).canConvertToInt() && point.get(1).isNumber(),
                            "local_time_curve point must be [minute,value]");
                    int minute = point.get(0).asInt();
                    require(minute >= 0 && minute <= 1439 && minute > lastMinute,
                            "local_time_curve minutes must be ordered and within one day");
                    require(finite(point.get(1).asDouble())
                                    && point.get(1).asDouble() >= -2
                                    && point.get(1).asDouble() <= 2,
                            "local_time_curve value is out of range");
                    lastMinute = minute;
                }
                yield 0;
            }
            default -> throw new IllegalArgumentException("unsupported animation node type: " + type);
        };
    }

    private int validateParticleEmitter(JsonNode params, boolean sprite) {
        Set<String> required = new HashSet<>(Set.of(
                "count", "shape", "color", "size_min", "size_max", "speed_min",
                "speed_max", "lifetime_min", "lifetime_max", "direction", "spread"));
        if (sprite) required.add("asset");
        Set<String> allowed = new HashSet<>(required);
        if (!sprite) allowed.add("align_direction");
        requireAllowedAndRequiredFields(
                params, allowed, required,
                sprite ? "sprite_emitter params" : "particle_emitter params");
        int count = requireIntRange(params, "count", 0, limits.maxParticles(),
                sprite ? "sprite_emitter" : "particle_emitter");
        String shape = requireText(params, "shape", "particle emitter");
        require(Set.of("circle", "petal", "star", "square", "line", "sprite").contains(shape),
                "particle emitter shape is invalid");
        require(sprite == "sprite".equals(shape), "sprite_emitter must use sprite shape only");
        if (sprite) requireImagePath(requireText(params, "asset", "sprite_emitter"), "sprite asset");
        requireColor(params, "color", "particle emitter");
        requireOrderedRange(params, "size_min", "size_max", 0.1, 256, "particle emitter");
        requireOrderedRange(params, "speed_min", "speed_max", 0, 1000, "particle emitter");
        requireOrderedRange(params, "lifetime_min", "lifetime_max", 0.05, 120,
                "particle emitter");
        requireNumberRange(params, "direction", -1000, 1000, "particle emitter");
        requireNumberRange(params, "spread", 0, Math.PI * 2, "particle emitter");
        if (params.has("align_direction")) {
            require(params.get("align_direction").isBoolean(),
                    "particle emitter align_direction must be boolean");
        }
        return count;
    }

    private void assertCapabilitiesMatch(JsonNode capabilities, JsonNode animation) {
        boolean pointer = containsNodeType(animation, "pointer_field")
                || containsNodeType(animation, "pointer_swirl")
                || containsNodeType(animation, "paired_eyes");
        boolean localTime = containsNodeType(animation, "local_time_curve");
        require(capabilities.path("pointer").asBoolean() == pointer,
                "manifest pointer capability does not match animation IR");
        require(capabilities.path("local_time").asBoolean() == localTime,
                "manifest local_time capability does not match animation IR");
    }

    private static boolean containsNodeType(JsonNode animation, String type) {
        for (JsonNode layer : animation.path("layers")) {
            for (JsonNode node : layer.path("nodes")) {
                if (type.equals(node.path("type").asText())) return true;
            }
        }
        return false;
    }

    private List<CentralEntry> parseCentralDirectory(byte[] archive) {
        int eocd = findSignatureBackwards(archive, 0x06054b50);
        require(eocd >= 0, "ZIP end-of-central-directory record is missing");
        require(readU16(archive, eocd + 4) == 0 && readU16(archive, eocd + 6) == 0,
                "multi-disk ZIP packages are forbidden");
        require(readU16(archive, eocd + 20) == 0, "ZIP archive comments are forbidden");
        int entryCount = readU16(archive, eocd + 10);
        long centralSize = readU32(archive, eocd + 12);
        long centralOffset = readU32(archive, eocd + 16);
        require(entryCount != 0xffff && centralSize != 0xffffffffL && centralOffset != 0xffffffffL,
                "ZIP64 packages are forbidden in schema v1");
        require(entryCount > 0 && entryCount <= limits.maxEntries(), "ZIP entry limit exceeded");
        require(centralOffset + centralSize <= eocd, "invalid ZIP central directory bounds");

        List<CentralEntry> entries = new ArrayList<>();
        Set<String> exact = new HashSet<>();
        Set<String> folded = new HashSet<>();
        Map<String, Boolean> entryKinds = new HashMap<>();
        int cursor = Math.toIntExact(centralOffset);
        String previous = null;
        for (int i = 0; i < entryCount; i++) {
            require(readU32(archive, cursor) == 0x02014b50L, "invalid ZIP central directory entry");
            int madeBy = readU16(archive, cursor + 4);
            int flags = readU16(archive, cursor + 8);
            int method = readU16(archive, cursor + 10);
            int dosTime = readU16(archive, cursor + 12);
            int dosDate = readU16(archive, cursor + 14);
            long compressed = readU32(archive, cursor + 20);
            long expanded = readU32(archive, cursor + 24);
            int nameLength = readU16(archive, cursor + 28);
            int extraLength = readU16(archive, cursor + 30);
            int commentLength = readU16(archive, cursor + 32);
            long externalAttributes = readU32(archive, cursor + 38);
            int next = cursor + 46 + nameLength + extraLength + commentLength;
            require(nameLength > 0 && next <= archive.length, "invalid ZIP entry metadata");
            String path = decodeUtf8(archive, cursor + 46, nameLength);
            requireSafePath(path);
            require(commentLength == 0, "ZIP entry comments are forbidden: " + path);
            require((flags & 1) == 0, "encrypted ZIP entries are forbidden: " + path);
            require(method == 0 || method == 8, "unsupported ZIP compression method: " + path);
            require(dosTime == 0 && dosDate == 0x21,
                    "ZIP entries must use the canonical 1980-01-01 timestamp: " + path);
            require(compressed <= limits.maxCompressedBytes(), "compressed entry limit exceeded: " + path);
            require(expanded <= limits.maxExpandedBytes(), "expanded entry limit exceeded: " + path);
            if (expanded > 0) {
                require(compressed > 0, "invalid zero compressed size: " + path);
                require(expanded <= compressed * (long) limits.maxCompressionRatio(),
                        "compression ratio limit exceeded: " + path);
            }
            int hostSystem = (madeBy >>> 8) & 0xff;
            int unixType = ((int) (externalAttributes >>> 16)) & 0170000;
            if (hostSystem == 3 && unixType != 0) {
                require(unixType == 0100000 || unixType == 0040000,
                        "non-regular ZIP entry is forbidden: " + path);
            }
            require(exact.add(path), "duplicate ZIP path: " + path);
            require(folded.add(path.toLowerCase(Locale.ROOT)),
                    "case-folded ZIP path collision: " + path);
            String collisionKey = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
            Boolean previousDirectory = entryKinds.putIfAbsent(collisionKey, path.endsWith("/"));
            require(previousDirectory == null || previousDirectory == path.endsWith("/"),
                    "ZIP file/directory path collision: " + path);
            require(previous == null || previous.compareTo(path) < 0,
                    "ZIP entries must be in canonical path order");
            previous = path;
            rejectForbiddenExtension(path);
            entries.add(new CentralEntry(path, compressed, expanded, path.endsWith("/")));
            cursor = next;
        }
        require(cursor == centralOffset + centralSize, "ZIP central directory size mismatch");
        return entries;
    }

    private Map<String, byte[]> readZipEntries(byte[] archive, List<CentralEntry> central)
            throws IOException {
        Map<String, CentralEntry> metadata = new HashMap<>();
        central.forEach(entry -> metadata.put(entry.path(), entry));
        Map<String, byte[]> files = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(
                new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String path = entry.getName();
                CentralEntry expected = metadata.get(path);
                require(expected != null, "local ZIP entry is absent from central directory: " + path);
                if (entry.isDirectory() || expected.directory()) {
                    require(entry.isDirectory() && expected.directory(),
                            "ZIP file/directory metadata mismatch: " + path);
                    zip.closeEntry();
                    continue;
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream(
                        (int) Math.min(expected.expandedSize(), 8192));
                byte[] buffer = new byte[8192];
                long entryBytes = 0;
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    entryBytes += read;
                    total += read;
                    require(entryBytes <= limits.maxExpandedBytes(),
                            "expanded entry limit exceeded: " + path);
                    require(total <= limits.maxExpandedBytes(), "total expanded package limit exceeded");
                    out.write(buffer, 0, read);
                }
                require(entryBytes == expected.expandedSize(),
                        "ZIP expanded size mismatch: " + path);
                require(files.put(path, out.toByteArray()) == null, "duplicate local ZIP path: " + path);
                zip.closeEntry();
            }
        }
        long expectedFiles = central.stream().filter(entry -> !entry.directory()).count();
        require(files.size() == expectedFiles, "ZIP local/central inventory mismatch");
        require(files.size() <= limits.maxEntries(), "ZIP entry limit exceeded");
        long rasterCount = files.keySet().stream().filter(ThemePackageSpec::isImagePath).count();
        require(rasterCount <= limits.maxRasterAssets(), "raster asset limit exceeded");
        files.forEach((path, content) -> {
            if (path.endsWith(".json")) {
                require(content.length <= limits.maxJsonBytes(), "JSON byte limit exceeded: " + path);
            }
            require(content.length > 0, "empty package file is forbidden: " + path);
        });
        return files;
    }

    private JsonNode parseJson(byte[] content, String path) throws IOException {
        require(content.length <= limits.maxJsonBytes(), "JSON byte limit exceeded: " + path);
        JsonNode node = json.readTree(content);
        require(node != null, "JSON document is empty: " + path);
        return node;
    }

    private static byte[] requiredComponent(
            Map<String, byte[]> files, JsonNode components, String field) {
        require(components.hasNonNull(field), "required component is null: " + field);
        return requiredFile(files, components.path(field).asText());
    }

    private static void requireComponentPresence(
            Map<String, byte[]> files, JsonNode components, String field) {
        if (components.hasNonNull(field)) requiredFile(files, components.path(field).asText());
    }

    private static byte[] requiredFile(Map<String, byte[]> files, String path) {
        byte[] content = files.get(path);
        require(content != null, "required package file is missing: " + path);
        return content;
    }

    private static byte[] readBounded(InputStream input, int limit, String label) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(Math.min(limit, 8192));
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            require(total <= limit, label + " limit exceeded");
            out.write(buffer, 0, read);
        }
        require(total > 0, label + " is empty");
        return out.toByteArray();
    }

    private static void requireLocalizedString(JsonNode node, String label) {
        requireObject(node, label);
        require(node.size() > 0, label + " must not be empty");
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            require(LOCALE.matcher(field.getKey()).matches(), label + " has invalid locale key");
            require(field.getValue().isTextual() && !field.getValue().asText().isBlank(),
                    label + " values must be non-blank strings");
            require(field.getValue().asText().length() <= 1024, label + " value is too long");
        }
        require(node.has("en"), label + ".en is required");
    }

    private static void requireVersion(JsonNode root, String label) {
        require(root.path("schema_version").canConvertToInt()
                        && root.path("schema_version").asInt() == SCHEMA_VERSION,
                label + ".schema_version must be 1");
    }

    private static void requireSemver(JsonNode root, String field, String label) {
        String value = requireText(root, field, label);
        require(SEMVER.matcher(value).matches(), label + "." + field + " must be SemVer");
    }

    private static String requirePath(JsonNode root, String field, boolean nullable) {
        require(root.has(field), field + " path is required");
        if (root.get(field).isNull()) {
            require(nullable, field + " path cannot be null");
            return null;
        }
        String path = requireText(root, field, "path");
        requireSafePath(path);
        return path;
    }

    private static void requireSafePath(String path) {
        require(path != null && !path.isBlank(), "package path must not be blank");
        require(path.equals(Normalizer.normalize(path, Normalizer.Form.NFC)),
                "package path must be NFC-normalized: " + path);
        require(!path.startsWith("/") && !path.startsWith("\\") && !path.contains("\\"),
                "absolute or backslash package path is forbidden: " + path);
        require(!path.matches("^[A-Za-z]:.*"), "drive-prefixed package path is forbidden: " + path);
        require(path.indexOf('\0') < 0 && path.chars().noneMatch(c -> c < 0x20 || c == 0x7f),
                "control character in package path: " + path);
        String candidate = path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        require(!candidate.isBlank(), "root directory entry is forbidden");
        for (String segment : candidate.split("/", -1)) {
            require(!segment.isBlank() && !".".equals(segment) && !"..".equals(segment),
                    "unsafe package path segment: " + path);
        }
    }

    private static void rejectForbiddenExtension(String path) {
        if (path.endsWith("/")) return;
        String lower = path.toLowerCase(Locale.ROOT);
        for (String extension : FORBIDDEN_EXTENSIONS) {
            require(!lower.endsWith(extension), "forbidden package file type: " + path);
        }
        boolean allowed = lower.equals("manifest.json")
                || lower.equals("integrity.json")
                || lower.equals("license.txt")
                || lower.equals("signature.ed25519")
                || lower.equals("source/project.json")
                || lower.startsWith("theme/") && lower.endsWith(".json")
                || lower.equals("theme/style.css")
                || lower.equals("theme/effects.css")
                || lower.startsWith("animation/") && lower.endsWith(".json")
                || isAllowedImageLocation(lower);
        require(allowed, "undeclared package file location or type: " + path);
    }

    private static boolean isImagePath(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        return IMAGE_EXTENSIONS.stream().anyMatch(lower::endsWith);
    }

    private static boolean isAllowedImageLocation(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        return isImagePath(lower) && (lower.startsWith("background/")
                || lower.startsWith("icon/")
                || lower.startsWith("previews/")
                || lower.startsWith("animation/assets/"));
    }

    private static void requireImagePath(String path, String label) {
        requireSafePath(path);
        require(isImagePath(path), label + " must be PNG, JPEG, or WebP");
    }

    private static void requireExtension(String value, String extension, String label) {
        require(value != null && value.toLowerCase(Locale.ROOT).endsWith(extension),
                label + " must end with " + extension);
    }

    private static void requireColor(JsonNode root, String field, String label) {
        require(isColor(requireText(root, field, label)), label + "." + field + " is invalid");
    }

    private static boolean isColor(String value) {
        if (value == null) return false;
        if (HEX_COLOR.matcher(value).matches()) return true;
        Matcher matcher = RGB_COLOR.matcher(value);
        if (!matcher.matches()) return false;
        boolean alpha = value.regionMatches(true, 0, "rgba", 0, 4);
        String[] parts = matcher.group(1).split(",", -1);
        if (parts.length != (alpha ? 4 : 3)) return false;
        try {
            for (int i = 0; i < 3; i++) {
                String channel = parts[i].trim();
                if (!channel.matches("\\d{1,3}")) return false;
                int number = Integer.parseInt(channel);
                if (number < 0 || number > 255) return false;
            }
            if (alpha) {
                BigDecimal opacity = new BigDecimal(parts[3].trim());
                if (opacity.compareTo(BigDecimal.ZERO) < 0
                        || opacity.compareTo(BigDecimal.ONE) > 0) return false;
            }
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static JsonNode requireObject(JsonNode node, String label) {
        require(node != null && node.isObject(), label + " must be an object");
        return node;
    }

    private static JsonNode requireArray(JsonNode root, String field, String label) {
        JsonNode node = root.get(field);
        require(node != null && node.isArray(), label + "." + field + " must be an array");
        return node;
    }

    private static String requireText(JsonNode root, String field, String label) {
        require(root != null && root.has(field) && root.get(field).isTextual()
                        && !root.get(field).asText().isBlank(),
                label + "." + field + " must be a non-blank string");
        return root.get(field).asText();
    }

    private static void requireBoolean(JsonNode root, String field, String label) {
        require(root.has(field) && root.get(field).isBoolean(),
                label + "." + field + " must be a boolean");
    }

    private static int requireIntRange(
            JsonNode root, String field, int min, int max, String label) {
        JsonNode value = root.get(field);
        require(value != null && value.isIntegralNumber() && value.canConvertToInt(),
                label + "." + field + " must be an integer");
        int number = value.asInt();
        require(number >= min && number <= max,
                label + "." + field + " must be between " + min + " and " + max);
        return number;
    }

    private static double requireNumberRange(
            JsonNode root, String field, double min, double max, String label) {
        JsonNode value = root.get(field);
        require(value != null && value.isNumber() && finite(value.asDouble()),
                label + "." + field + " must be a finite number");
        double number = value.asDouble();
        require(number >= min && number <= max,
                label + "." + field + " is out of range");
        return number;
    }

    private static void requireOrderedRange(
            JsonNode root, String minField, String maxField,
            double lower, double upper, String label) {
        double min = requireNumberRange(root, minField, lower, upper, label);
        double max = requireNumberRange(root, maxField, lower, upper, label);
        require(min <= max, label + "." + minField + " must not exceed " + maxField);
    }

    private static void requireId(String id, String label) {
        require(ID.matcher(id).matches(), label + " is invalid");
    }

    private static void requireExactFields(JsonNode node, Set<String> expected, String label) {
        Set<String> actual = new HashSet<>();
        node.fieldNames().forEachRemaining(actual::add);
        Set<String> missing = new HashSet<>(expected);
        missing.removeAll(actual);
        Set<String> unknown = new HashSet<>(actual);
        unknown.removeAll(expected);
        require(missing.isEmpty(), label + " missing fields: " + missing);
        require(unknown.isEmpty(), label + " contains unknown fields: " + unknown);
    }

    private static void requireAllowedAndRequiredFields(
            JsonNode node, Set<String> allowed, Set<String> required, String label) {
        Set<String> actual = new HashSet<>();
        node.fieldNames().forEachRemaining(actual::add);
        Set<String> missing = new HashSet<>(required);
        missing.removeAll(actual);
        Set<String> unknown = new HashSet<>(actual);
        unknown.removeAll(allowed);
        require(missing.isEmpty(), label + " missing fields: " + missing);
        require(unknown.isEmpty(), label + " contains unknown fields: " + unknown);
    }

    private static boolean finite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    private static String sha256(byte[] content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content);
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private static int findSignatureBackwards(byte[] bytes, int signature) {
        int min = Math.max(0, bytes.length - 65_557);
        for (int i = bytes.length - 22; i >= min; i--) {
            if (readU32(bytes, i) == Integer.toUnsignedLong(signature)) return i;
        }
        return -1;
    }

    private static int readU16(byte[] bytes, int offset) {
        require(offset >= 0 && offset + 2 <= bytes.length, "truncated ZIP metadata");
        return Short.toUnsignedInt(ByteBuffer.wrap(bytes, offset, 2)
                .order(ByteOrder.LITTLE_ENDIAN).getShort());
    }

    private static long readU32(byte[] bytes, int offset) {
        require(offset >= 0 && offset + 4 <= bytes.length, "truncated ZIP metadata");
        return Integer.toUnsignedLong(ByteBuffer.wrap(bytes, offset, 4)
                .order(ByteOrder.LITTLE_ENDIAN).getInt());
    }

    private static String decodeUtf8(byte[] bytes, int offset, int length) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, offset, length))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("ZIP path is not valid UTF-8", e);
        }
    }

    private static String decodeUtf8Content(byte[] bytes, String label) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException(label + " is not valid UTF-8", e);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    private record CentralEntry(
            String path, long compressedSize, long expandedSize, boolean directory) {}

    public static final class ValidatedPackage {
        private final JsonNode manifest;
        private final JsonNode tokens;
        private final JsonNode shell;
        private final JsonNode animation;
        private final JsonNode animationFallback;
        private final Map<String, byte[]> files;

        private ValidatedPackage(
                JsonNode manifest,
                JsonNode tokens,
                JsonNode shell,
                JsonNode animation,
                JsonNode animationFallback,
                Map<String, byte[]> files) {
            this.manifest = manifest.deepCopy();
            this.tokens = tokens.deepCopy();
            this.shell = shell.deepCopy();
            this.animation = animation.deepCopy();
            this.animationFallback = animationFallback.deepCopy();
            LinkedHashMap<String, byte[]> copied = new LinkedHashMap<>();
            files.forEach((path, bytes) -> copied.put(path, bytes.clone()));
            this.files = Map.copyOf(copied);
        }

        public JsonNode manifest() {
            return manifest.deepCopy();
        }

        public JsonNode tokens() {
            return tokens.deepCopy();
        }

        public JsonNode shell() {
            return shell.deepCopy();
        }

        public JsonNode animation() {
            return animation.deepCopy();
        }

        public JsonNode animationFallback() {
            return animationFallback.deepCopy();
        }

        public Set<String> paths() {
            return files.keySet();
        }

        public byte[] file(String path) {
            byte[] content = files.get(path);
            return content == null ? null : content.clone();
        }
    }

    public record Limits(
            int maxCompressedBytes,
            int maxExpandedBytes,
            int maxEntries,
            int maxCompressionRatio,
            int maxJsonBytes,
            int maxJsonDepth,
            int maxRasterAssets,
            int maxRasterPixels,
            int maxRasterDimension,
            int maxAnimationLayers,
            int maxAnimationNodes,
            int maxAnimationDepth,
            int maxParticles) {

        public static Limits defaults() {
            return new Limits(
                    20 * 1024 * 1024,
                    60 * 1024 * 1024,
                    200,
                    50,
                    256 * 1024,
                    32,
                    12,
                    32_000_000,
                    8192,
                    32,
                    512,
                    16,
                    600);
        }
    }
}
