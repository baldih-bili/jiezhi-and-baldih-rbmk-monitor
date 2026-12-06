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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * SSS 32 路光源的"三者对齐"自测哨兵（对齐上游 DFC 5.8.0 的自检）。
 *
 * <p>屏幕空间聚光灯的 Java 侧数组长度、着色器 {@code uniform ... [N]} 声明、
 * 片元循环上限 {@code for (int i = 0; i < N; i++)} 必须严格一致：对不上不会报错，
 * 只会静默截断光源或让着色器越界读到垃圾。改错任何一个都必须让本测试变红。</p>
 *
 * <p>纯源码级检查，不加载 Forge / OpenGL 类，可在普通 JVM 下跑。</p>
 */
public class SpotlightAlignmentTest {

    private static final int EXPECTED = 32;
    private static final File SPOTLIGHTS =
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
    public void javaConstantIs32() throws IOException {
        Matcher m = Pattern.compile("MAX_LIGHTS\\s*=\\s*(\\d+)").matcher(read(SPOTLIGHTS));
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
        Matcher m = Pattern.compile("for\\s*\\(\\s*int\\s+i\\s*=\\s*0\\s*;\\s*i\\s*<\\s*(\\d+)\\s*;").matcher(read(DEPTH_PASS));
        assertTrue("fragment light loop not found", m.find());
        assertEquals("light loop bound must be 32", EXPECTED, Integer.parseInt(m.group(1)));
    }

    @Test
    public void omniIsPackedIntoLightConeZ() throws IOException {
        String src = read(DEPTH_PASS);
        // GLSL 侧必须 mix(..., uLightCone[i].z) 做全向判定
        assertTrue("shader must read uLightCone[i].z for omni flag",
                src.contains("uLightCone[i].z"));
        assertTrue("shader must use mix() for spot (not plain smoothstep)",
                Pattern.compile("spot\\s*=\\s*mix\\(").matcher(src).find());
        // Java 侧必须把 spotlights.omni[i] 上传到 uLightCone 的第三个分量
        // Java 侧：glUniform4f(uniformLightCone...) 这次调用里必须出现 omni[i]
        Matcher up = Pattern.compile(
                "glUniform4f\\(\\s*uniformLightCone[^;]*?omni\\[i\\]", Pattern.DOTALL).matcher(src);
        assertTrue("Java must upload omni[i] into uLightCone", up.find());
    }

    @Test
    public void signTypeAndApiPresent() throws IOException {
        String lt = read(LIGHT_TYPE);
        assertTrue("LightType.SIGN missing", Pattern.compile("\\bSIGN\\s*\\(").matcher(lt).find());
        assertTrue("LightType.omni() missing", Pattern.compile("boolean\\s+omni\\s*\\(").matcher(lt).find());

        String api = read(API);
        for (String method : new String[]{"getLightPos", "getLightColor", "getLightRange", "getLightType"}) {
            assertTrue("ISpotLightSource." + method + " missing", api.contains(method));
        }
        // TileAlarmLight 必须实现该接口
        assertTrue("TileAlarmLight must implement ISpotLightSource",
                read(TILE).contains("ISpotLightSource"));
    }
}
