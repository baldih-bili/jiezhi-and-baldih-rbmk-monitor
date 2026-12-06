package com.jiezhirbmkmod.compat;

import com.jiezhirbmkmod.block.TileRbmkSiren;
import net.minecraft.util.math.Vec3d;

/**
 * 节枝 SSS 接口桥接实体：只在节枝 5.8+ 接口确实存在时才由
 * {@link JiezhiCompat#hasApi()} 守护加载，避免 5.7.x 的类加载崩溃。
 *
 * <p>本类继承真正的警报器实体逻辑，只额外 implements 节枝的公开接口；
 * 四个方法全部委托给父类的同语义方法，不含任何自有渲染实现。
 * 由于带 {@code @Optional.Interface}，即便节枝被卸载，Forge 也会在
 * 加载本类时剥掉接口，不会留下悬空的 {@code NoClassDefFoundError}。</p>
 */
@net.minecraftforge.fml.common.Optional.Interface(
        iface = "com.jiezhimod.api.ISpotLightSource", modid = "jiezhimod")
public class TileRbmkSirenJiezhi extends TileRbmkSiren
        implements com.jiezhimod.api.ISpotLightSource {

    @Override
    public Vec3d getLightPos() {
        return super.getLightPos();
    }

    @Override
    public int getLightColor() {
        return super.getLightColor();
    }

    @Override
    public float getLightRange() {
        return super.getLightRange();
    }

    @Override
    @net.minecraftforge.fml.common.Optional.Method(modid = "jiezhimod")
    public com.jiezhimod.client.render.LightType getLightType() {
        return com.jiezhimod.client.render.LightType.SIGN;
    }
}
