package com.jiezhirbmkmod.verify;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertTrue;

/**
 * v18.8 新功能的源码级哨兵：只检查文件存在与关键接线，不加载 Forge 类。
 */
public class Feature18_8SentinelTest {

    private static final String SRC = "src/main/java/com/jiezhirbmkmod/";
    private static final String RES = "src/main/resources/assets/jiezhirbmkmod/";

    @Test
    public void newItemsAreRegisteredBoundAndTranslated() throws IOException {
        String items = read(SRC + "item/ModItems.java");
        assertTrue("数据卡带未注册", items.contains("new ItemDataCartridge()"));
        assertTrue("结构扫描仪未注册", items.contains("new ItemStructureScanner()"));
        assertTrue("数据卡带注册名缺失", items.contains("rbmk_data_cartridge")
                || read(SRC + "item/ItemDataCartridge.java").contains("rbmk_data_cartridge"));
        assertTrue("结构扫描仪注册名缺失", read(SRC + "item/ItemStructureScanner.java")
                .contains("rbmk_structure_scanner"));

        String proxy = read(SRC + "proxy/RbmkClientProxy.java");
        assertTrue("卡带物品模型未绑定", proxy.contains("rbmk_data_cartridge"));
        assertTrue("扫描仪物品模型未绑定", proxy.contains("rbmk_structure_scanner"));

        String[] langs = {"en_us.lang", "zh_cn.lang"};
        for (String lang : langs) {
            String text = read(RES + "lang/" + lang);
            assertTrue(lang + " 缺少卡带名称", text.contains("item.rbmk_data_cartridge.name="));
            assertTrue(lang + " 缺少扫描仪名称", text.contains("item.rbmk_structure_scanner.name="));
            assertTrue(lang + " 缺少时间线标题", text.contains("gui.jiezhirbmkmod.timeline.title="));
        }
        assertTrue(new File(RES + "models/item/rbmk_data_cartridge.json").isFile());
        assertTrue(new File(RES + "models/item/rbmk_structure_scanner.json").isFile());
        assertTrue(new File(RES + "textures/items/rbmk_data_cartridge.png").isFile());
        assertTrue(new File(RES + "textures/items/rbmk_structure_scanner.png").isFile());
        assertTrue(new File(RES + "recipes/rbmk_data_cartridge.json").isFile());
        assertTrue(new File(RES + "recipes/rbmk_structure_scanner.json").isFile());
    }

    @Test
    public void timelinePacketAndGuiAreWired() throws IOException {
        String net = read(SRC + "network/ModNetwork.java");
        assertTrue("协议代号未同步到警报器后端变更", net.contains("PROTOCOL = 13"));
        assertTrue("时间线包 30 未注册", net.contains("MessageDutyTimeline.class, 30, Side.SERVER"));
        assertTrue("时间线包 31 未注册", net.contains("MessageDutyTimeline.class, 31, Side.CLIENT"));
        assertTrue("GUI id 未分配", read(SRC + "proxy/CommonProxy.java")
                .contains("GUI_DUTY_TIMELINE = 14"));
        assertTrue("客户端 GUI 未注册", read(SRC + "proxy/RbmkClientProxy.java")
                .contains("new com.jiezhirbmkmod.client.gui.GuiDutyTimeline()"));

        String term = read(SRC + "network/msg/MessageTerminalCommand.java");
        assertTrue("timeline 命令缺失", term.contains("\"timeline\""));
        assertTrue("link 命令缺失", term.contains("\"link\""));
        assertTrue("cartridge 命令缺失", term.contains("\"cartridge\""));

        assertTrue("审计未接入时间线", read(SRC + "dfc/AuditLog.java").contains("DutyTimeline.record"));
        assertTrue("SCRAM 未接入时间线", read(SRC + "util/RbmkAuditLogger.java").contains("DutyTimeline.record"));
        assertTrue("告警未接入时间线", read(SRC + "block/TileRbmkMonitorScreen.java")
                .contains("DutyTimeline.record"));
        assertTrue("时间线导出未实现", read(SRC + "dfc/DutyTimeline.java").contains("duty_timeline.html"));
    }

    @Test
    public void alarmLinkChainHasAllActionsAndConfigFix() throws IOException {
        String link = read(SRC + "dfc/AlarmLinkChain.java");
        String[] actions = {"alarm", "scram", "audit", "msg", "redstone", "light"};
        for (String action : actions) {
            assertTrue("联动动作缺失: " + action, link.contains("ACTION_" + action.toUpperCase()));
        }
        assertTrue("联动规则未落盘", link.contains("rbmk_link.json"));
        assertTrue("联动未接入时间线", link.contains("DutyTimeline.record"));

        // v18.8 自查修掉的真 bug：allowThresholdWatch 只写不读，重启后审批丢失
        String cfg = read(SRC + "dfc/RbmkConfig.java");
        assertTrue("allowThresholdWatch 启动未加载", cfg.contains(
                "allowThresholdWatch = cfg.getBoolean(\"allowThresholdWatch\""));
        assertTrue("allowAlarmLink 配置缺失", cfg.contains("allowAlarmLink = cfg.getBoolean"));
    }

    @Test
    public void sirenRendererSelectionReachesBothRenderers() throws IOException {
        String gui = read(SRC + "client/gui/GuiRbmkSiren.java");
        String tile = read(SRC + "block/TileRbmkSiren.java");
        String packet = read(SRC + "network/msg/MessageSirenTune.java");
        String collector = read(SRC + "client/render/AlarmSpotlights.java");
        // v18.8.3：渲染后端从单一切换按钮拆成「节枝 / Baldih」两个独立按钮，
        // 始终都画出来；API 不可用时只置灰节枝按钮，不再用 fallback 文案掩盖。
        assertTrue("节枝按钮未接入", gui.contains("id == ID_RENDER_JIEZHI"));
        assertTrue("Baldih 按钮未接入", gui.contains("id == ID_RENDER_BALDIH"));
        assertTrue("节枝按钮未画", gui.contains("new GuiButton(ID_RENDER_JIEZHI"));
        assertTrue("Baldih 按钮未画", gui.contains("new GuiButton(ID_RENDER_BALDIH"));
        assertTrue("节枝按钮未置灰", gui.contains("jz.enabled = api"));
        assertTrue("选中态未高亮", gui.contains("this.tint(this.jiezhiRenderer ? ID_RENDER_JIEZHI : ID_RENDER_BALDIH)"));
        String zh = read("src/main/resources/assets/jiezhirbmkmod/lang/zh_cn.lang");
        assertTrue("语言键缺失", zh.contains("gui.jiezhirbmkmod.siren.renderer.jiezhi_off="));
        assertTrue("节枝短标签缺失", zh.contains("gui.jiezhirbmkmod.siren.renderer.btn_jiezhi="));
        assertTrue("Baldih 短标签缺失", zh.contains("gui.jiezhirbmkmod.siren.renderer.btn_baldih="));
        assertTrue(gui.contains("this.flash, this.jiezhiRenderer));"));
        // v18.8.1：主类不得再 implements 节枝接口，接口实现下沉到按 API 可用性
        // 才加载的桥接子类；hasJiezhiRenderer 改走 JiezhiCompat 版本探针。
        assertTrue("主类不应再硬接节枝接口", !tile.contains("implements ITickable, com.jiezhimod.api.ISpotLightSource"));
        assertTrue("主类不应含 com.jiezhimod 类型", !tile.contains("com.jiezhimod."));
        String bridge = read(SRC + "compat/TileRbmkSirenJiezhi.java");
        assertTrue("桥接类缺少 Optional.Interface", bridge.contains("Optional.Interface"));
        assertTrue("桥接类未实现节枝接口", bridge.contains("implements com.jiezhimod.api.ISpotLightSource"));
        String compat = read(SRC + "compat/JiezhiCompat.java");
        assertTrue("版本探针未限定 5.8+", compat.contains("Integer.parseInt(parts[1]) >= 8"));
        assertTrue("版本探针未做接口存在性检查", compat.contains("Class.forName(IFACE"));
        assertTrue(tile.contains("usesJiezhiRenderer() ? activeLightColor() : 0"));
        assertTrue(tile.contains("this.jiezhiRenderer && hasJiezhiRenderer()"));
        assertTrue(tile.contains("c.getBoolean(\"JiezhiRenderer\")"));
        assertTrue(tile.contains("c.setBoolean(\"JiezhiRenderer\", this.jiezhiRenderer)"));
        assertTrue(collector.contains("!siren.usesJiezhiRenderer() && siren.activeLightColor() != 0"));
        assertTrue(packet.contains("buf.isReadable() && buf.readBoolean()"));
        assertTrue(packet.contains("msg.flash, msg.jiezhiRenderer"));
        // 重复发包已移除：服务端 handler 不再显式 sendToAllAround
        assertTrue("服务端仍在重复发包", !packet.contains(
                "new MessageSirenTune(world, msg.pos, tile)"));
        // 客户端 handler 判空
        assertTrue("客户端 handler 未判空 mc", packet.contains("if (mc == null)"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }
}
