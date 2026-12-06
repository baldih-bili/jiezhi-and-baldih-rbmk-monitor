package com.jiezhirbmkmod.verify;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertTrue;

/**
 * Regression guard for the 18.6.4 rendering bug: Forge 1.12.2 looks up
 * TileEntitySpecialRenderers by the EXACT tile class. Binding a renderer to a
 * parent does not cover subclasses, so every screen tile class with a live
 * renderer must be bound explicitly in RbmkClientProxy.
 *
 * The check enumerates TileEntity classes whose name suggests a screen and
 * verifies each appears in at least one bindTileEntitySpecialRenderer call.
 */
public class RendererBindingTest {
    private static final File PROXY = new File(
            "src/main/java/com/jiezhirbmkmod/proxy/RbmkClientProxy.java");
    private static final File BLOCK_DIR = new File("src/main/java/com/jiezhirbmkmod/block");

    private static final Pattern TILE_CLASS = Pattern.compile(
            "public\\s+(?:static\\s+)?class\\s+(Tile\\w*Screen\\w*)\\b");
    private static final Pattern BIND_ARG = Pattern.compile(
            "bindTileEntitySpecialRenderer\\s*\\(([^,]+)\\s*,");

    @Test
    public void everyScreenTileHasExplicitRendererBinding() throws IOException {
        assertTrue("client proxy missing: " + PROXY, PROXY.isFile());
        String proxy = new String(Files.readAllBytes(PROXY.toPath()), StandardCharsets.UTF_8);

        List<String> bound = new ArrayList<>();
        Matcher bm = BIND_ARG.matcher(proxy);
        while (bm.find()) {
            String arg = bm.group(1).trim();
            // Strip .class FIRST, then take the segment after the last dot so
            // both TileRbmkX and com.jiezhirbmkmod.block.TileRbmkX normalize.
            arg = arg.replace(".class", "").trim();
            int dot = arg.lastIndexOf('.');
            bound.add(dot >= 0 ? arg.substring(dot + 1) : arg);
        }

        List<String> errors = new ArrayList<>();
        File[] files = BLOCK_DIR.listFiles((d, n) -> n.startsWith("Tile") && n.endsWith(".java"));
        if (files != null) {
            for (File f : files) {
                String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                Matcher m = TILE_CLASS.matcher(text);
                while (m.find()) {
                    String tile = m.group(1);
                    if (!containsBound(bound, tile)) {
                        errors.add(tile + " (" + f.getName()
                                + ") has no explicit TESR binding in RbmkClientProxy");
                    }
                }
            }
        }
        assertTrue(errors.toString(), errors.isEmpty());
    }

    private static boolean containsBound(List<String> bound, String tile) {
        for (String b : bound) {
            if (b.equals(tile) || b.endsWith("." + tile)) return true;
        }
        return false;
    }
}
