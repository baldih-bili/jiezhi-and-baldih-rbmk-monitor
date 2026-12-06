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
        assertTrue(gui.contains("this.jiezhiRenderer = !this.jiezhiRenderer"));
        assertTrue(gui.contains("this.flash, this.jiezhiRenderer));"));
        assertTrue(tile.contains("implements ITickable, com.jiezhimod.api.ISpotLightSource"));
        assertTrue(tile.contains("usesJiezhiRenderer() ? activeLightColor() : 0"));
        assertTrue(tile.contains("this.jiezhiRenderer && hasJiezhiRenderer()"));
        assertTrue(tile.contains("c.getBoolean(\"JiezhiRenderer\")"));
        assertTrue(tile.contains("c.setBoolean(\"JiezhiRenderer\", this.jiezhiRenderer)"));
        assertTrue(collector.contains("!siren.usesJiezhiRenderer() && siren.activeLightColor() != 0"));
        assertTrue(packet.contains("buf.isReadable() && buf.readBoolean()"));
        assertTrue(packet.contains("msg.flash, msg.jiezhiRenderer"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }
}
