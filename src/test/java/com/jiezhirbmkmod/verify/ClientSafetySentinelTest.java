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
 * 两条客户端安全哨兵（纯源码扫描，不加载 Forge 类）：
 *
 * <ol>
 * <li>凡 addInformation 签名里用到 ITooltipFlag（客户端类）的方法，必须标
 *     {@code @SideOnly(Side.CLIENT)}，否则专用服务端加载该类时可能
 *     NoClassDefFoundError；</li>
 * <li>GuiRbmkPatrol.acceptBound 是网络包入口，畸形/被截断的 long[] 必须
 *     先做 null/长度校验才能取 [0..2]，否则打开巡屏 GUI 时客户端数组越界。</li>
 * </ol>
 */
public class ClientSafetySentinelTest {
    private static final File SRC_DIR = new File("src/main/java");
    private static final File PATROL = new File(
            "src/main/java/com/jiezhirbmkmod/client/gui/GuiRbmkPatrol.java");

    private static final Pattern ADD_INFO = Pattern.compile("public void addInformation\\s*\\(");
    private static final Pattern SIDE_ONLY = Pattern.compile(
            "@SideOnly\\(\\s*(?:value\\s*=\\s*)?Side\\.CLIENT\\s*\\)");

    @Test
    public void tooltipOverridesAreClientOnly() throws IOException {
        List<String> errors = new ArrayList<String>();
        for (File f : javaFiles(SRC_DIR)) {
            String text = read(f);
            if (text.indexOf("ITooltipFlag") < 0) {
                continue;
            }
            Matcher m = ADD_INFO.matcher(text);
            while (m.find()) {
                String pre = text.substring(Math.max(0, m.start() - 400), m.start());
                if (!SIDE_ONLY.matcher(pre).find()) {
                    errors.add(f.getName() + " 的 addInformation 引用 ITooltipFlag "
                            + "但缺少 @SideOnly(Side.CLIENT)");
                }
            }
        }
        assertTrue(errors.toString(), errors.isEmpty());
    }

    @Test
    public void patrolBoundArrayIsLengthChecked() throws IOException {
        String text = read(PATROL);
        int start = text.indexOf("public static void acceptBound(");
        assertTrue("找不到 GuiRbmkPatrol.acceptBound", start >= 0);
        int end = text.indexOf("\n    }", start);
        assertTrue("acceptBound 方法体不完整", end > start);
        String body = text.substring(start, end);
        int guard = body.indexOf("p == null || p.length < 3");
        int add = body.indexOf("BOUND.add(");
        assertTrue("acceptBound 缺少 null/长度校验", guard >= 0);
        assertTrue("acceptBound 必须从校验之后才能写入 BOUND", guard < add);
    }

    /**
     * 18.8.3：禁止任何面板再自写 mouseDragged 拖动控件。
     *
     * <p>报警灯 RGB/转速滑条的根因就是自写 Slider 覆写 mouseDragged 却没有
     * isMouseDown 闸 —— 拖动被广播时四根一起跟着鼠标跑、值全变成同一个。
     * 原版 GuiSlider 首行判 isMouseDown，天生只动被按住那根。这里锁住：
     * 客户端 GUI 里不得再出现 mouseDragged 覆写（注释提到不算）。</p>
     */
    @Test
    public void noCustomMouseDraggedInGui() throws IOException {
        File guiDir = new File("src/main/java/com/jiezhirbmkmod/client/gui");
        List<String> offenders = new ArrayList<String>();
        for (File f : javaFiles(guiDir)) {
            String text = read(f);
            for (String line : text.split("\\n")) {
                String trimmed = line.trim();
                if (trimmed.startsWith("//") || trimmed.startsWith("*")) {
                    continue;
                }
                if (trimmed.contains("void mouseDragged(")) {
                    offenders.add(f.getName() + ": " + trimmed);
                }
            }
        }
        assertTrue("GUI 里出现自写 mouseDragged 控件（会重现四滑条同动 bug）: "
                + offenders.toString(), offenders.isEmpty());
    }

    /**
     * 断电/待机屏幕必须显示得出来：RbmkScreenCanvas.ensureTexture() 不得再用
     * glTexImage2D(..., null) 把 DynamicTexture 构造时分配的存储清空 —— 那会让
     * 纹理变成未定义（全黑），渲染出来就是一块看不到「待机/POWER」的黑屏。
     */
    @Test
    public void screenCanvasTextureIsNotClearedAfterAllocation() throws IOException {
        File canvas = new File(
                "src/main/java/com/jiezhirbmkmod/client/dfc/RbmkScreenCanvas.java");
        String text = read(canvas);
        int start = text.indexOf("private void ensureTexture()");
        assertTrue("找不到 RbmkScreenCanvas.ensureTexture", start >= 0);
        int end = text.indexOf("\n    }", start);
        assertTrue("ensureTexture 方法体不完整", end > start);
        String body = text.substring(start, end);
        // 注释里解释历史 bug 时会提到 glTexImage2D，只检查真实代码行
        boolean clears = false;
        for (String line : body.split("\\n")) {
            String t = line.trim();
            if (t.startsWith("//") || t.startsWith("*")) {
                continue;
            }
            if (t.contains("glTexImage2D")) {
                clears = true;
            }
        }
        assertTrue("ensureTexture 不得用 glTexImage2D 清空刚分配的纹理（断电屏幕会变全黑）",
                !clears);
        assertTrue("待机画面不得用近黑底", text.contains("this.rect(0, 0, 256, 192, 0xFF1B2733)"));
    }

    /**
     * 屏幕黑屏根因：裸 GL13.glActiveTexture 只改真实 GL 状态，不改
     * GlStateManager 的 activeTextureUnit 缓存。之后 bindTexture 会用缓存
     * 索引查 textureState，可能直接跳过 glBindTexture，面板采到旧纹理（黑）。
     * SSS 把缓存切到 lightmap unit 后尤其容易触发。锁住：client 下不得
     * 直接调 glActiveTexture，必须走 GlStateManager.setActiveTexture。
     */
    @Test
    public void noRawGlActiveTextureInClient() throws IOException {
        File clientDir = new File("src/main/java/com/jiezhirbmkmod/client");
        List<String> offenders = new ArrayList<String>();
        for (File f : javaFiles(clientDir)) {
            for (String line : read(f).split("\\n")) {
                String t = line.trim();
                if (t.startsWith("//") || t.startsWith("*")) {
                    continue;
                }
                if (t.contains("glActiveTexture(")) {
                    offenders.add(f.getName() + ": " + t);
                }
            }
        }
        assertTrue("client 里发现裸 glActiveTexture（会绕过 GlStateManager 缓存导致黑屏）: "
                + offenders.toString(), offenders.isEmpty());
    }

    /**
     * 任何 GlStateManager.bindTexture 之前，活动纹理单元必须显式切回默认单元。
     * 否则 SSS 把 GlStateManager.activeTextureUnit 缓存切到 lightmap 后，
     * bindTexture 会查 textureState[1] 并跳过真正的 glBindTexture，屏幕全黑。
     */
    @Test
    public void bindTextureSwitchesToDefaultUnitFirst() throws IOException {
        // 只看屏幕渲染器：DepthCapture/DepthDebugPass 用的是自管 GL 管线，
        // 它们刻意裸调 glActiveTexture + glBindTexture，不走 GlStateManager 缓存。
        File dfcDir = new File("src/main/java/com/jiezhirbmkmod/client/dfc");
        List<String> offenders = new ArrayList<String>();
        for (File f : javaFiles(dfcDir)) {
            String[] lines = read(f).split("\\n");
            for (int i = 0; i < lines.length; ++i) {
                String t = lines[i].trim();
                if (t.startsWith("//") || t.startsWith("*")) {
                    continue;
                }
                if (!t.contains("GlStateManager.bindTexture(")) {
                    continue;
                }
                // 往上 6 行内必须同时出现 setActiveTexture 和 defaultTexUnit
                //（源码里这两个 token 跨两行：setActiveTexture(\n ...defaultTexUnit)）
                boolean sawSet = false;
                boolean sawDefault = false;
                for (int j = Math.max(0, i - 6); j <= i; ++j) {
                    if (lines[j].contains("setActiveTexture")) sawSet = true;
                    if (lines[j].contains("defaultTexUnit")) sawDefault = true;
                }
                if (!sawSet || !sawDefault) {
                    offenders.add(f.getName() + ":" + (i + 1) + " " + t);
                }
            }
        }
        assertTrue("dfc 渲染器 bindTexture 前未切回默认纹理单元（屏幕可能黑屏）: "
                + offenders.toString(), offenders.isEmpty());
    }

    /**
     * 屏幕永久黑屏根因：clientBootElapsedMs() 在开机时间未同步时返回
     * Long.MAX_VALUE，RbmkScreenCanvas.render() 用它算 bucket=phase/step，
     * 恒定不变 → 一旦 pixelDirty 被清，渲染永久早退，画布再不重绘。
     * 锁住：不得返回 Long.MAX_VALUE，且必须有随时间推进的兜底。
     */
    @Test
    public void bootElapsedNeverPinnedAtMaxValue() throws IOException {
        File tile = new File(
                "src/main/java/com/jiezhirbmkmod/block/TileRbmkMonitorScreen.java");
        String text = read(tile);
        int start = text.indexOf("public long clientBootElapsedMs()");
        assertTrue("找不到 clientBootElapsedMs", start >= 0);
        int end = text.indexOf("\n    }", start);
        assertTrue("方法体不完整", end > start);
        String body = text.substring(start, end);
        assertTrue("clientBootElapsedMs 不得返回 Long.MAX_VALUE（会让屏幕渲染永久早退黑屏）",
                !body.contains("return Long.MAX_VALUE"));
        assertTrue("开机时间未同步时必须有时钟推进兜底",
                body.contains("System.currentTimeMillis()"));
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static List<File> javaFiles(File dir) {
        List<File> out = new ArrayList<File>();
        File[] entries = dir.listFiles();
        if (entries == null) {
            return out;
        }
        for (File f : entries) {
            if (f.isDirectory()) {
                out.addAll(javaFiles(f));
            } else if (f.getName().endsWith(".java")) {
                out.add(f);
            }
        }
        return out;
    }
}
