package com.jiezhirbmkmod.verify;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Regression guard for the resource binding bugs fixed in 18.6.4:
 *   - blockstates pointing at models/rbmk_x.json instead of models/block/rbmk_x.json
 *   - models referencing textures that do not exist
 *   - items/blocks whose translation key has no zh_cn entry
 *
 * Pure file scan: no Minecraft classes are loaded, so it runs in a plain JVM.
 */
public class ResourceConsistencyTest {
    private static final File ASSETS = new File("src/main/resources/assets/jiezhirbmkmod");
    private static final File JAVA = new File("src/main/java");

    private static final Pattern MODEL_REF = Pattern.compile("\"model\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern PARENT_REF = Pattern.compile("\"parent\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern TEX_VALUE = Pattern.compile("\"([a-zA-Z]+)\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern LANG_KEY = Pattern.compile("^([^#=\\n]+)=", Pattern.MULTILINE);
    private static final Pattern SET_TRANSLATION_KEY = Pattern.compile(
            "setTranslationKey\\(\\s*\"([^\"]+)\"\\s*\\)");
    private static final Pattern REGISTRY_NAME = Pattern.compile(
            "setRegistryName\\(\\s*\"[^\"]+\"\\s*,\\s*\"([^\"]+)\"\\s*\\)");

    @Test
    public void blockstateModelsExist() throws IOException {
        File dir = new File(ASSETS, "blockstates");
        assertTrue("blockstates directory missing: " + dir, dir.isDirectory());
        List<String> errors = new ArrayList<>();
        for (File f : jsonFiles(dir)) {
            String text = read(f);
            Matcher m = MODEL_REF.matcher(text);
            while (m.find()) {
                String model = m.group(1);
                if (model.startsWith("minecraft:")) continue;
                String path = stripNamespace(model);
                File target = new File(ASSETS, "models/" + path + ".json");
                if (!target.isFile()) {
                    errors.add(f.getName() + " -> " + model + " missing " + target.getPath());
                }
            }
        }
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void modelTexturesExist() throws IOException {
        List<String> errors = new ArrayList<>();
        File models = new File(ASSETS, "models");
        for (File f : jsonFiles(models)) {
            String rel = models.toPath().relativize(f.toPath()).toString()
                    .replace('\\', '/').replaceFirst("\\.json$", "");
            Map<String, String> textures = resolveTextures("jiezhirbmkmod:" + rel,
                    new HashSet<String>(), errors);
            for (Map.Entry<String, String> e : textures.entrySet()) {
                String value = e.getValue();
                if (value.startsWith("#")) continue;
                String ns = "minecraft";
                String path = value;
                int colon = value.indexOf(':');
                if (colon >= 0) {
                    ns = value.substring(0, colon);
                    path = value.substring(colon + 1);
                }
                if ("minecraft".equals(ns)) continue; // vanilla textures are always present
                File texture = new File(ASSETS.getParentFile().getParentFile(),
                        ns + "/textures/" + path + ".png");
                // Also support the common assets/<ns>/textures/<path> layout
                if (!texture.isFile()) {
                    texture = new File(ASSETS.getParentFile(),
                            "textures/" + path + ".png");
                }
                if (!texture.isFile()) {
                    errors.add(rel + " texture " + e.getKey() + " -> " + value + " missing");
                }
            }
        }
        assertTrue(errors.toString(), errors.isEmpty());
    }

    private Map<String, String> resolveTextures(String modelId, Set<String> seen,
                                                 List<String> errors) throws IOException {
        Map<String, String> out = new HashMap<>();
        if (!seen.add(modelId)) return out;
        String path = stripNamespace(modelId);
        File file = new File(ASSETS, "models/" + path + ".json");
        if (!file.isFile()) {
            errors.add("model " + modelId + " missing");
            return out;
        }
        String text = read(file);
        Matcher parent = PARENT_REF.matcher(text);
        if (parent.find()) {
            String p = parent.group(1);
            if (!p.startsWith("minecraft:") && !p.contains(":")) p = "minecraft:" + p;
            if (!p.startsWith("minecraft:")) out.putAll(resolveTextures(p, seen, errors));
        }
        Matcher m = TEX_VALUE.matcher(text);
        while (m.find()) out.put(m.group(1), m.group(2));
        return out;
    }

    @Test
    public void translationKeysPresent() throws IOException {
        File zh = new File(ASSETS, "lang/zh_cn.lang");
        File en = new File(ASSETS, "lang/en_us.lang");
        assertTrue("zh_cn.lang missing", zh.isFile());
        assertTrue("en_us.lang missing", en.isFile());
        Set<String> zhKeys = langKeys(read(zh));
        Set<String> enKeys = langKeys(read(en));

        List<String> errors = new ArrayList<>();
        for (File f : javaFiles(JAVA)) {
            String text = read(f);
            Matcher m = SET_TRANSLATION_KEY.matcher(text);
            while (m.find()) {
                String key = m.group(1);
                // Forge prefixes blocks with tile. and items with item.
                boolean inZh = zhKeys.contains("tile." + key + ".name")
                        || zhKeys.contains("item." + key + ".name");
                boolean inEn = enKeys.contains("tile." + key + ".name")
                        || enKeys.contains("item." + key + ".name");
                if (!inZh) errors.add(f.getName() + " -> " + key + " missing zh_cn name");
                if (!inEn) errors.add(f.getName() + " -> " + key + " missing en_us name");
            }
        }
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void registryNamesUnique() throws IOException {
        // Guard the 18.6.2 crash: a subclass must not call setRegistryName after
        // its superclass already did. Each registry id should be declared once.
        Map<String, List<String>> owners = new HashMap<>();
        for (File f : javaFiles(JAVA)) {
            Matcher m = REGISTRY_NAME.matcher(read(f));
            while (m.find()) {
                owners.computeIfAbsent(m.group(1), k -> new ArrayList<>()).add(f.getName());
            }
        }
        List<String> errors = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : owners.entrySet()) {
            if (e.getValue().size() > 1) {
                errors.add("registry id " + e.getKey() + " set in multiple files: " + e.getValue());
            }
        }
        assertTrue(errors.toString(), errors.isEmpty());
    }

    private static String stripNamespace(String id) {
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(colon + 1) : id;
    }

    private static Set<String> langKeys(String text) {
        Set<String> keys = new HashSet<>();
        Matcher m = LANG_KEY.matcher(text);
        while (m.find()) keys.add(m.group(1));
        return keys;
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static List<File> jsonFiles(File dir) {
        List<File> out = new ArrayList<>();
        File[] files = dir.listFiles((d, name) -> name.endsWith(".json"));
        if (files != null) for (File f : files) if (f.isFile()) out.add(f);
        return out;
    }

    private static List<File> javaFiles(File dir) {
        List<File> out = new ArrayList<>();
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) out.addAll(javaFiles(f));
                else if (f.getName().endsWith(".java")) out.add(f);
            }
        }
        return out;
    }
}
