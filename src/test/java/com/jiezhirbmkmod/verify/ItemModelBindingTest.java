package com.jiezhirbmkmod.verify;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertTrue;

/**
 * 18.7.1 回归守卫：rbmk_router / rbmk_patrol / rbmk_issuer 的掉落物与手持图标
 * 曾经是紫黑 missing model。原因是物品模型拿 block model 当 parent、
 * 且绑定走 Item.getItemFromBlock() 的判空分支 —— 任一步取不到就静默跳过。
 *
 * <p>修复：物品模型改成 item/generated + 自己的 items/ 贴图；绑定直接用
 * 已注册的 ItemBlock 常量。本测试纯源码级检查，不加载 Forge。</p>
 */
public class ItemModelBindingTest {

    private static final String ROOT = "src/main/resources/assets/jiezhirbmkmod/";
    private static final File PROXY = new File(
            "src/main/java/com/jiezhirbmkmod/proxy/RbmkClientProxy.java");
    private static final String[] NAMES = {"rbmk_router", "rbmk_patrol", "rbmk_issuer"};
    private static final String[] ITEMBLOCKS = {
            "ITEM_RBMK_ROUTER", "ITEM_RBMK_PATROL", "ITEM_RBMK_ISSUER"};

    private static String read(String path) throws IOException {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void itemModelsUseGeneratedWithOwnTexture() throws IOException {
        for (String name : NAMES) {
            String model = read(ROOT + "models/item/" + name + ".json");
            assertTrue(name + " item model must use item/generated",
                    model.contains("item/generated"));
            assertTrue(name + " item model must point at items/ texture",
                    model.contains("jiezhirbmkmod:items/" + name));
            File tex = new File(ROOT + "textures/items/" + name + ".png");
            assertTrue(name + " item texture missing: " + tex, tex.isFile() && tex.length() > 0);
        }
    }

    @Test
    public void bindingsUseRegisteredItemBlockConstants() throws IOException {
        String proxy = new String(Files.readAllBytes(PROXY.toPath()), StandardCharsets.UTF_8);
        for (int i = 0; i < NAMES.length; i++) {
            String literal = "jiezhirbmkmod:" + NAMES[i];
            int at = proxy.indexOf(literal);
            assertTrue(NAMES[i] + " binding missing in client proxy", at >= 0);
            // 绑定这一行必须用 ModBlocks.ITEM_* 常量，而不是 Item.getItemFromBlock()
            String line = proxy.substring(Math.max(0, at - 120), at);
            assertTrue(NAMES[i] + " binding must use registered " + ITEMBLOCKS[i],
                    line.contains(ITEMBLOCKS[i]));
        }
    }
}
