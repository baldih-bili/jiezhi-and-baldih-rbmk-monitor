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

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }
}
