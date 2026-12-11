package com.jiezhirbmkmod.verify;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertTrue;

/**
 * 4/1 愚人节彩蛋的源码级哨兵：只查源码结构，不加载 Forge 类。
 * 核心约束：非 4/1 必须零副作用；台词原文固定；创造栏隐藏与 give 检测都必须过日期闸门。
 */
public class AprilFoolsEggTest {

    private static final String SRC = "src/main/java/com/jiezhirbmkmod/";
    private static final String EGG = SRC + "dfc/AprilFoolsEasterEgg.java";

    private static String read(String p) throws IOException {
        return new String(Files.readAllBytes(new File(p).toPath()), StandardCharsets.UTF_8);
    }

    /** 提取某方法体（按大括号配对，简单场景够用） */
    private static String methodBody(String src, String signature) {
        int i = src.indexOf(signature);
        if (i < 0) {
            return "";
        }
        int b = src.indexOf('{', i);
        int depth = 0;
        for (int j = b; j < src.length(); j++) {
            if (src.charAt(j) == '{') depth++;
            else if (src.charAt(j) == '}') {
                depth--;
                if (depth == 0) return src.substring(b, j + 1);
            }
        }
        return "";
    }

    @Test
    public void eggClassAndRegistrationExist() throws IOException {
        String egg = read(EGG);
        assertTrue("彩蛋类缺失", egg.contains("class AprilFoolsEasterEgg"));
        String main = read(SRC + "RbmkMonitorMod.java");
        assertTrue("彩蛋 tick 事件未注册",
                main.contains("AprilFoolsEasterEgg.class")
                        || main.contains("new com.jiezhirbmkmod.dfc.AprilFoolsEasterEgg()"));
    }

    @Test
    public void exactEggLineIsFixed() throws IOException {
        String egg = read(EGG);
        assertTrue("台词原文不对（注意原文是 jeizhirbmkmod）",
                egg.contains("[jeizhirbmkmod]显示屏功能撤销了，中国式家长太神奇了"));
    }

    @Test
    public void allEggEffectsGatedByAprilFirst() throws IOException {
        String egg = read(EGG);
        // 日期闸门：必须用系统日期 4/1
        String isActive = methodBody(egg, "public static boolean isActive()");
        assertTrue("isActive 未检测月份", isActive.contains("getMonthValue() == 4"));
        assertTrue("isActive 未检测日期", isActive.contains("getDayOfMonth() == 1"));

        // 创造栏隐藏：必须先过闸门再清空
        String filter = methodBody(egg, "public static void filterCreativeList(");
        assertTrue("创造栏隐藏未过日期闸门", filter.contains("if (!isActive())"));
        assertTrue("创造栏隐藏未清空列表", filter.contains(".clear()"));

        // give 检测：必须在闸门之后才遍历玩家
        String tick = methodBody(egg, "public void onServerTick(");
        int gate = tick.indexOf("if (!isActive())");
        int loop = tick.indexOf("for (EntityPlayer player");
        assertTrue("give 检测缺少日期闸门", gate >= 0);
        assertTrue("give 检测在闸门之前就遍历玩家（非4/1有副作用）", gate < loop);
        assertTrue("台词发送缺失", tick.contains("sendMessage"));
    }

    @Test
    public void creativeTabsCallFilter() throws IOException {
        String blocks = read(SRC + "block/ModBlocks.java");
        int n = blocks.contains("AprilFoolsEasterEgg.filterCreativeList(list)") ? countOccurrences(blocks,
                "AprilFoolsEasterEgg.filterCreativeList(list)") : 0;
        assertTrue("两个创造栏都必须接入彩蛋过滤（实际 " + n + " 处）", n >= 2);
    }

    @Test
    public void noRedInEgg() throws IOException {
        String egg = read(EGG);
        // 彩蛋不涉及颜色，确保没有引入红色系（用户要求整体无红）
        assertTrue("彩蛋类不应含红色", !egg.contains("#FF0000") && !egg.contains("0xFFFF0000"));
    }

    private static int countOccurrences(String s, String sub) {
        int c = 0, i = 0;
        while ((i = s.indexOf(sub, i)) >= 0) {
            c++;
            i += sub.length();
        }
        return c;
    }
}
