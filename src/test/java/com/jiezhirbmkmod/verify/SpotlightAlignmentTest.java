package com.jiezhirbmkmod.verify;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 屏幕空间光照的"三方对齐"自测：Java 槽位数、着色器 uniform 声明、片元循环上限
 * 必须完全一致；本模组自己的光源形态枚举与接入 API 也必须齐全。
 *
 * <p>纯源码级检查，不加载 Forge / OpenGL 类。</p>
 */
public class SpotlightAlignmentTest {

    private static final int EXPECTED = 32;
    private static final File COLLECTOR =
            new File("src/main/java/com/jiezhirbmkmod/client/render/AlarmSpotlights.java");
    private static final File DEPTH_PASS =
            new File("src/main/java/com/jiezhirbmkmod/client/render/DepthDebugPass.java");
    private static final File LIGHT_TYPE =
            new File("src/main/java/com/jiezhirbmkmod/client/render/LightType.java");
    private static final File API =
            new File("src/main/java/com/jiezhirbmkmod/api/ISpotLightSource.java");
    private static final File TILE =
            new File("src/main/java/com/jiezhirbmkmod/block/TileAlarmLight.java");

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void javaCapacityIs32() throws IOException {
        Matcher m = Pattern.compile("MAX_LIGHTS\\s*=\\s*(\\d+)").matcher(read(COLLECTOR));
        assertTrue("AlarmSpotlights.MAX_LIGHTS not found", m.find());
        assertEquals("MAX_LIGHTS must be 32", EXPECTED, Integer.parseInt(m.group(1)));
    }

    @Test
    public void shaderUniformArraysAre32() throws IOException {
        String src = read(DEPTH_PASS);
        String[] names = {"uLightPos", "uLightDir", "uLightColorRange", "uLightCone", "uLightPlane"};
        for (String name : names) {
            Matcher m = Pattern.compile("uniform\\s+\\w+\\s+" + name + "\\s*\\[(\\d+)\\]").matcher(src);
            assertTrue("uniform " + name + " declaration not found", m.find());
            assertEquals(name + " must be [32]", EXPECTED, Integer.parseInt(m.group(1)));
        }
    }

    @Test
    public void shaderLoopBoundIs32() throws IOException {
        Matcher m = Pattern.compile("for\\s*\\(\\s*int\\s+i\\s*=\\s*0\\s*;\\s*i\\s*<\\s*(\\d+)\\s*;")
                .matcher(read(DEPTH_PASS));
        assertTrue("fragment light loop not found", m.find());
        assertEquals("light loop bound must be 32", EXPECTED, Integer.parseInt(m.group(1)));
    }

    @Test
    public void omniFlagIsPackedIntoLightConeZ() throws IOException {
        String src = read(DEPTH_PASS);
        assertTrue("shader must read uLightCone[i].z for omni flag",
                src.contains("uLightCone[i].z"));
        assertTrue("shader must use mix() for spot (not plain smoothstep)",
                Pattern.compile("spot\\s*=\\s*mix\\(").matcher(src).find());
        Matcher up = Pattern.compile(
                "glUniform4f\\(\\s*uniformLightCone[^;]*?omni\\[i\\]", Pattern.DOTALL).matcher(src);
        assertTrue("Java must upload omni[i] into uLightCone", up.find());
    }

    @Test
    public void lightModesAndApiPresent() throws IOException {
        String lt = read(LIGHT_TYPE);
        for (String mode : new String[]{"POST", "BRACKET", "PENDANT", "POINT"}) {
            assertTrue("LightType." + mode + " missing",
                    Pattern.compile("\\b" + mode + "\\s*\\(").matcher(lt).find());
        }
        assertTrue("LightType.omni() missing", Pattern.compile("boolean\\s+omni\\s*\\(").matcher(lt).find());

        String api = read(API);
        for (String method : new String[]{"getLightPos", "getLightColor", "getLightRange", "getLightType"}) {
            assertTrue("ISpotLightSource." + method + " missing", api.contains(method));
        }
        assertTrue("TileAlarmLight must implement ISpotLightSource",
                read(TILE).contains("ISpotLightSource"));
    }

    /** 独立实现特征：分片登记 + 有序槽位表 + 感知亮度归一化。 */
    @Test
    public void independentCollectorDesign() throws IOException {
        String src = read(COLLECTOR);
        assertTrue("must use slice-based incremental scan",
                Pattern.compile("SCAN_SLICES\\s*=\\s*\\d+").matcher(src).find());
        assertTrue("must keep an ordered slot table",
                Pattern.compile("insertOrdered\\s*\\(").matcher(src).find());
        assertTrue("must use perceptual luma normalisation",
                src.contains("LUMA_R") && src.contains("TARGET_LUMA"));
    }

    /** 源码里不得再出现外部模组的名字或版本号。 */
    @Test
    public void noPortedStamp() throws IOException {
        File[] files = {COLLECTOR,
                new File("src/main/java/com/jiezhirbmkmod/client/render/RenderAlarmLight.java"),
                new File("src/main/java/com/jiezhirbmkmod/client/render/AlarmBeam.java"), API};
        for (File f : files) {
            String s = read(f).toLowerCase();
            assertTrue(f.getName() + " still mentions DFC", !s.contains("dfc"));
            assertTrue(f.getName() + " still mentions jeizhi", !s.contains("jeizhi"));
            assertTrue(f.getName() + " still mentions 5.8.0", !s.contains("5.8.0"));
            assertTrue(f.getName() + " still mentions 5.7", !s.contains("5.7"));
        }
    }
}
