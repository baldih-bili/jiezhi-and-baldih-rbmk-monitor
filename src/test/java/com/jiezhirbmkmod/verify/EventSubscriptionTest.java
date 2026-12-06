package com.jiezhirbmkmod.verify;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertTrue;

/**
 * Regression guard for the 18.6.3 startup crash: FML* lifecycle events extend
 * FMLEvent, NOT net.minecraftforge.fml.common.eventhandler.Event, so they must
 * never be subscribed with @SubscribeEvent on the Forge event bus. They are
 * delivered through @Mod.EventHandler methods on the @Mod class instead.
 *
 * Source-level check: no Forge classes are loaded, so it runs in a plain JVM.
 */
public class EventSubscriptionTest {
    private static final File JAVA = new File("src/main/java");

    private static final Pattern SUBSCRIBE_METHOD = Pattern.compile(
            "@SubscribeEvent\\s+public\\s+void\\s+\\w+\\s*\\(\\s*([\\w.]+)\\s+\\w+\\s*\\)");
    private static final List<String> FORBIDDEN = Arrays.asList(
            "FMLServerStartingEvent", "FMLPreInitializationEvent",
            "FMLInitializationEvent", "FMLPostInitializationEvent",
            "FMLConstructionEvent", "FMLServerAboutToStartEvent",
            "FMLServerStartedEvent", "FMLServerStoppingEvent",
            "FMLServerStoppedEvent", "FMLClientSetupEvent",
            "FMLLoadCompleteEvent", "FMLStateEvent", "FMLEvent");

    @Test
    public void lifecycleEventsAreNotSubscribedToForgeBus() throws IOException {
        List<String> errors = new ArrayList<>();
        for (File f : javaFiles(JAVA)) {
            String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
            Matcher m = SUBSCRIBE_METHOD.matcher(text);
            while (m.find()) {
                String type = m.group(1);
                String simple = type.substring(type.lastIndexOf('.') + 1);
                if (FORBIDDEN.contains(simple)) {
                    errors.add(f.getPath() + " subscribes " + type
                            + " with @SubscribeEvent; use @Mod.EventHandler instead");
                }
            }
        }
        assertTrue(errors.toString(), errors.isEmpty());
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
