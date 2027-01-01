package com.jiezhirbmkmod.verify;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * v18.9.1 源码级哨兵：
 * 1) 1/1 元旦彩蛋的日期闸门、台词原文与全部开机触发点；
 * 2) 真实版屏幕“点亮状态”判定修复（isPowered 统一收口）与真实版终端放置初始断电。
 */
public class NewYearEggTest {

    private static final String SRC = "src/main/java/com/jiezhirbmkmod/";
    private static final String EGG = SRC + "dfc/NewYearEasterEgg.java";
    private static final String SCREEN = SRC + "block/TileRbmkMonitorScreen.java";
    private static final String SCREEN_BLOCK = SRC + "block/BlockRbmkScreen.java";
    private static final String TERMINAL = SRC + "block/TileRbmkTerminal.java";
    private static final String TERMINAL_BLOCK = SRC + "block/BlockRbmkTerminal.java";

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

    // ============================================================ 元旦彩蛋

    @Test
    public void eggLineIsExact() throws IOException {
        String egg = read(EGG);
        assertTrue("彩蛋台词缺失或改字",
                egg.contains("彩蛋！今天是元旦，作者在这里说新年快乐！"));
        assertTrue("台词常量名变更", egg.contains("EGG_LINE"));
    }

    @Test
    public void dateGateIsJanuaryFirst() throws IOException {
        String egg = read(EGG);
        String isActive = methodBody(egg, "public static boolean isActive()");
        assertTrue("日期闸门缺失", isActive.length() > 0);
        assertTrue("未检测月份 1 月", isActive.contains("getMonthValue() == 1"));
        assertTrue("未检测日期 1 日", isActive.contains("getDayOfMonth() == 1"));
        assertTrue("必须用系统本地日期 LocalDate.now()", isActive.contains("LocalDate.now()"));
    }

    @Test
    public void sendIsGatedAndGuarded() throws IOException {
        String egg = read(EGG);
        String send = methodBody(egg, "public static void onDisplayStarted(");
        assertTrue("发送入口缺失", send.length() > 0);
        assertTrue("缺少空玩家守卫", send.contains("player == null"));
        assertTrue("缺少客户端守卫", send.contains("player.world.isRemote"));
        int gate = send.indexOf("if (!isActive())");
        int msg = send.indexOf("sendMessage");
        assertTrue("缺少日期闸门", gate >= 0);
        assertTrue("日期闸门必须早于 sendMessage（非 1/1 不能发消息）", gate > 0 && gate < msg);
        assertTrue("发送的必须是彩蛋台词", send.contains("new TextComponentString(EGG_LINE)"));
    }

    @Test
    public void allStartupPathsCallTheEgg() throws IOException {
        String screen = read(SCREEN);
        String toggle = methodBody(screen, "public void togglePower(@Nullable EntityPlayer player)");
        int onBranch = toggle.indexOf("if (this.powered)");
        int eggCall = toggle.indexOf("NewYearEasterEgg.onDisplayStarted(player)");
        assertTrue("普通屏 togglePower 未调用彩蛋", eggCall >= 0);
        assertTrue("彩蛋必须在 this.powered 为真的分支（只有开机才触发）", onBranch >= 0 && onBranch < eggCall);

        String realClick = methodBody(screen, "public boolean handleRealClick(EntityPlayer player)");
        assertTrue("真实版屏幕切到 ON 时未调用彩蛋",
                realClick.contains("this.realPowerState == RealPower.ON && beforeState != RealPower.ON")
                        && realClick.contains("NewYearEasterEgg.onDisplayStarted(player)"));

        String block = read(SCREEN_BLOCK);
        String placed = methodBody(block, "public void onBlockPlacedBy(");
        int powerOn = placed.indexOf("t.powerOn();");
        int placedEgg = placed.indexOf("NewYearEasterEgg.onDisplayStarted((EntityPlayer)placer)");
        assertTrue("普通屏放置（自动开机）未调用彩蛋", placedEgg >= 0 && powerOn >= 0 && powerOn < placedEgg);

        String term = read(TERMINAL);
        String termClick = methodBody(term, "public boolean handleRealClick(EntityPlayer player)");
        assertTrue("真实版终端切到 ON 时未调用彩蛋",
                termClick.contains("this.realPowerState == RealPower.ON && beforeState != RealPower.ON")
                        && termClick.contains("NewYearEasterEgg.onDisplayStarted(player)"));

        String termBlock = read(TERMINAL_BLOCK);
        String termPlaced = methodBody(termBlock, "public void onBlockPlacedBy(");
        assertTrue("普通落地终端放置时未调用彩蛋",
                termPlaced.contains("NewYearEasterEgg.onDisplayStarted((EntityPlayer) placer)"));
    }

    // ============================================================ 真实版屏点亮判定

    @Test
    public void realScreensReportPoweredFromMainsState() throws IOException {
        String screen = read(SCREEN);
        String body = methodBody(screen, "public boolean isPowered()");
        assertTrue("isPowered 必须区分真实版屏", body.contains("isRealScreen()"));
        assertTrue("真实版屏点亮 = 市电状态 ON",
                body.contains("realPowerState == RealPower.ON"));
        // 内部依赖“是否点亮”的闸门必须走统一入口，不能再读旧 powered 字段
        assertFalse("evalAlert 仍读旧 powered 字段",
                methodBody(screen, "protected void evalAlert()").contains("this.powered ?"));
        assertFalse("fireSiren 仍读旧 powered 字段",
                methodBody(screen, "private void fireSiren(boolean crit)").contains("!this.powered ||"));
        assertFalse("rawRedstone 仍读旧 powered 字段",
                methodBody(screen, "private boolean rawRedstone()").contains("!this.powered ||"));
        assertFalse("keepSirenAlive 仍读旧 powered 字段",
                methodBody(screen, "private void keepSirenAlive()").contains("!this.powered ||"));
    }

    @Test
    public void realScreenToggleGoesThroughMainsStateMachine() throws IOException {
        String screen = read(SCREEN);
        String toggle = methodBody(screen, "public void togglePower(@Nullable EntityPlayer player)");
        int realRoute = toggle.indexOf("if (this.isRealScreen())");
        int call = toggle.indexOf("this.handleRealClick(player)");
        assertTrue("真实版屏的 togglePower 必须走市电状态机", realRoute >= 0 && call > realRoute);
    }

    @Test
    public void realTerminalBootsOffOnPlacement() throws IOException {
        String termBlock = read(TERMINAL_BLOCK);
        String placed = methodBody(termBlock, "public void onBlockPlacedBy(");
        assertTrue("真实版终端放置时必须置 OFF", placed.contains("setRealPowerState(RealPower.OFF)"));
    }
}
