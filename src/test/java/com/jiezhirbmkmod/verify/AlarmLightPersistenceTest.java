package com.jiezhirbmkmod.verify;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertTrue;

/**
 * v18.8.1 报警灯"设置无法保存"修复的源码级哨兵。
 *
 * <p>根因：{@code writeToNBT} 从不写 SpotMode/Trigger，但 readFromNBT 会读；
 * 且 getUpdateTag 也不带这两个字段、onDataPacket 不解析。结果是面板切换的模式
 * 重启就丢、客户端永远停在默认。这里锁住四处接线，防止回退。</p>
 */
public class AlarmLightPersistenceTest {

    private static final String TILE =
            "src/main/java/com/jiezhirbmkmod/block/TileAlarmLight.java";
    private static final String GUI =
            "src/main/java/com/jiezhirbmkmod/client/gui/GuiAlarmLightPanel.java";

    @Test
    public void modesAreWrittenAndReadInEveryNbtPath() throws IOException {
        String s = read(TILE);
        assertTrue("缺少统一写模式的 writeModes", s.contains("private void writeModes(NBTTagCompound c)"));
        assertTrue("writeModes 没写 SpotMode", s.contains("c.setInteger(\"SpotMode\", this.spotMode)"));
        assertTrue("writeModes 没写 Trigger", s.contains("c.setInteger(\"Trigger\", this.triggerMode)"));
        assertTrue("缺少统一读模式的 readModes", s.contains("private void readModes(NBTTagCompound c)"));

        int writeNbt = s.indexOf("public NBTTagCompound writeToNBT");
        int updateTag = s.indexOf("public NBTTagCompound getUpdateTag");
        assertTrue("writeToNBT 没调用 writeModes",
                s.substring(writeNbt, updateTag).contains("this.writeModes(compound)"));
        int onData = s.indexOf("public void onDataPacket");
        assertTrue("getUpdateTag 没调用 writeModes",
                s.substring(updateTag, onData).contains("this.writeModes(c)"));

        int handleUpdate = s.indexOf("public void handleUpdateTag");
        assertTrue("onDataPacket 没调用 readModes",
                s.substring(onData, handleUpdate).contains("this.readModes(c)"));
        assertTrue("handleUpdateTag 没调用 readModes",
                s.substring(handleUpdate).contains("this.readModes(tag)"));
    }

    @Test
    public void saveAndCancelLabelsExist() throws IOException {
        String gui = read(GUI);
        assertTrue("保存按钮未用 save 键", gui.contains("alarm_light.save"));
        assertTrue("取消按钮缺失", gui.contains("alarm_light.cancel"));
        for (String lang : new String[]{"zh_cn.lang", "en_us.lang"}) {
            String text = read("src/main/resources/assets/jiezhirbmkmod/lang/" + lang);
            assertTrue(lang + " 缺少 save 键", text.contains("gui.jiezhirbmkmod.alarm_light.save="));
        }
    }

    /**
     * v18.8.3：R/G/B/转速必须用原版 GuiSlider。
     *
     * <p>自写 Slider 的 mouseDragged 没有 isMouseDown 闸，GuiScreen 把拖动广播
     * 给所有按钮时四根一起跟着鼠标跑、值全变成同一个；原版 GuiSlider 只在
     * isMouseDown 为真时响应，天生只动被按住的那一根。同时值变化要回调发包，
     * 不必再点「保存」。</p>
     */
    @Test
    public void slidersUseVanillaGuiSliderAndCommit() throws IOException {
        String gui = read(GUI);
        assertTrue("未改用原版 GuiSlider", gui.contains("new GuiSlider("));
        assertTrue("自写 Slider 内部类未删除", !gui.contains("private class Slider"));
        assertTrue("缺少原版滑条回调接口",
                gui.contains("GuiPageButtonList.GuiResponder"));
        assertTrue("缺少滑条值回调",
                gui.contains("public void setEntryValue(int id, float value)"));
        assertTrue("值回调未转发",
                gui.contains("GuiAlarmLightPanel.this.onSliderChanged(id, value)"));
        assertTrue("缺少滑条变化入口",
                gui.contains("private void onSliderChanged(int id, float value)"));
        // 变化必须走 AUTO_KEEP：只改颜色/转速，不动联动状态
        int start = gui.indexOf("private void onSliderChanged(int id, float value)");
        int end = gui.indexOf('}', gui.indexOf('}', start) + 1);
        assertTrue("滑条变化未用 AUTO_KEEP",
                gui.substring(start, end).contains("send(MessageAlarmLight.AUTO_KEEP)"));
        // 四根滑条都还在，id 0..3
        assertTrue("R 滑条缺失", gui.contains("new GuiSlider(this.sliderResponder, 0,"));
        assertTrue("G 滑条缺失", gui.contains("new GuiSlider(this.sliderResponder, 1,"));
        assertTrue("B 滑条缺失", gui.contains("new GuiSlider(this.sliderResponder, 2,"));
        assertTrue("转速滑条缺失", gui.contains("new GuiSlider(this.sliderResponder, 3,"));
    }

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }
}
