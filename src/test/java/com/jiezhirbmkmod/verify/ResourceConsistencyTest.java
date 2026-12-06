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
                // Forge 1.12 resolves a blockstate model name relative to the
                // block model folder: <name> -> models/block/<name>.json.
                // The 18.8.3 blockstates used "block/<name>" here, which Forge
                // expanded to models/block/block/<name>.json and produced the
                // purple/black missing-model blocks. Keep this assertion on the
                // correct models/block/ path so that regression is caught.
                String blockPath = path.startsWith("block/") ? path.substring("block/".length()) : path;
                File target = new File(ASSETS, "models/block/" + blockPath + ".json");
                if (!target.isFile()) {
                    errors.add(f.getName() + " -> " + model + " missing " + target.getPath());
                }
                if (path.startsWith("block/")) {
                    errors.add(f.getName() + " -> " + model
                            + " uses redundant 'block/' prefix (Forge will double it)");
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
                // Forge prefixes blocks with tile. and items with item. The two
                // must not be interchangeable: 18.8.3 shipped an issuer whose
                // only name key was item.rbmk_issuer.name while the Block looked
                // up tile.rbmk_issuer.name, so the hotbar showed the raw key.
                // Pick the prefix from the class name (Block* / Item*).
                String prefix = f.getName().startsWith("Block") ? "tile."
                        : f.getName().startsWith("Item") ? "item." : null;
                String wanted = prefix == null ? null : prefix + key + ".name";
                if (wanted != null) {
                    if (!zhKeys.contains(wanted)) {
                        errors.add(f.getName() + " -> " + wanted + " missing zh_cn name");
                    }
                    if (!enKeys.contains(wanted)) {
                        errors.add(f.getName() + " -> " + wanted + " missing en_us name");
                    }
                } else {
                    boolean inZh = zhKeys.contains("tile." + key + ".name")
                            || zhKeys.contains("item." + key + ".name");
                    boolean inEn = enKeys.contains("tile." + key + ".name")
                            || enKeys.contains("item." + key + ".name");
                    if (!inZh) errors.add(f.getName() + " -> " + key + " missing zh_cn name");
                    if (!inEn) errors.add(f.getName() + " -> " + key + " missing en_us name");
                }
            }
        }
        assertTrue(errors.toString(), errors.isEmpty());
    }

    /**
     * 18.8.4：1.12.2 Forge 只接受对象型 ingredient（{"item": "..."}），
     * 36 个配方曾写成裸字符串（"minecraft:sugar"），导致全部解析失败、
     * 合成表整体失效（日志里 30+ 条 "Expcted ingredient to be a object"）。
     * 源码级锁住：ingredients 数组里不得出现引号包裹的纯字符串元素。
     */
    @Test
    public void recipeIngredientsAreObjects() throws IOException {
        File dir = new File(ASSETS, "recipes");
        assertTrue("recipes directory missing: " + dir, dir.isDirectory());
        List<String> errors = new ArrayList<>();
        // 匹配 ingredients 数组到其结束方括号，再找数组元素里的裸字符串
        Pattern INGREDIENTS = Pattern.compile(
                "\"ingredients\"\\s*:\\s*\\[(.*?)\\]", Pattern.DOTALL);
        // A bare ingredient is a string sitting directly at an array slot:
        // preceded by '[' or ',' (and whitespace) and followed by ',' or ']'.
        // The object form {"item": "mod:name"} has ':' before the string, so
        // it does not match.
        Pattern BARE_STRING = Pattern.compile(
                "(?:^|[\\[,])\\s*\"([a-z0-9_.-]+:[a-z0-9_./-]+)\"\\s*(?=[,\\]]|$)",
                Pattern.MULTILINE);
        for (File f : jsonFiles(dir)) {
            String text = read(f);
            Matcher m = INGREDIENTS.matcher(text);
            while (m.find()) {
                Matcher s = BARE_STRING.matcher(m.group(1));
                while (s.find()) {
                    errors.add(f.getName() + " -> bare string ingredient: " + s.group(1));
                }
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
