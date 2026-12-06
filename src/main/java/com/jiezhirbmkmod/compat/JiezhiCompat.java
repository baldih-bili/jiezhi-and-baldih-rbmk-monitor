package com.jiezhirbmkmod.compat;

import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.ModContainer;

/**
 * 节枝（JiezhiMod）SSS 渲染接口的运行时探针。
 *
 * <h3>为什么不能在 TileRbmkSiren 上直接 implements 节枝接口</h3>
 * 节枝的 {@code ISpotLightSource} 是 5.8.0 才新增的。如果用
 * {@code @Optional.Interface(iface=..., modid="jiezhimod")} 硬接，Forge 只按
 * <b>modid 是否已加载</b>决定是否剥离接口——装了节枝 5.7.x 时 modid 同样加载，
 * 接口不会被剥离，但那个版本根本没有此类，加载方块实体时直接
 * {@code NoClassDefFoundError}。所以改成：主类不引用任何节枝类型，
 * 只有本探针确认「5.x + 接口确实存在」时才去加载实现了接口的桥接子类。
 *
 * <p>本类<b>不得</b>出现任何 {@code com.jiezhimod.*} 的编译期引用，
 * 全部用字符串反射，保证专用服 / 未装节枝时也能安全加载。
 */
public final class JiezhiCompat {

    public static final String MODID = "jiezhimod";
    private static final String IFACE = "com.jiezhimod.api.ISpotLightSource";
    private static final String LIGHT_TYPE = "com.jiezhimod.client.render.LightType";

    private static Boolean cached;

    private JiezhiCompat() {
    }

    /** 节枝 5.x 且公开 SSS 接口可用时返回 true（结果缓存，进程内不变）。 */
    public static boolean hasApi() {
        if (cached == null) {
            cached = detect();
        }
        return cached.booleanValue();
    }

    private static boolean detect() {
        try {
            if (!Loader.isModLoaded(MODID)) {
                return false;
            }
            ModContainer container = Loader.instance().getIndexedModList().get(MODID);
            if (container == null || !isFiveEightOrNewer(container.getVersion())) {
                return false;
            }
            ClassLoader cl = JiezhiCompat.class.getClassLoader();
            // 只检查类是否存在，不做初始化、不解析方法签名，避免挨个版本去猜接口细节
            Class.forName(IFACE, false, cl);
            Class.forName(LIGHT_TYPE, false, cl);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 严格限定 5.x 且次版本 >= 8；其它大版本一律按不可用处理。 */
    public static boolean isFiveEightOrNewer(String version) {
        if (version == null) {
            return false;
        }
        String[] parts = version.split("[.\\-_+]");
        try {
            int major = Integer.parseInt(parts[0]);
            if (major != 5 || parts.length < 2) {
                return false;
            }
            return Integer.parseInt(parts[1]) >= 8;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** 仅供测试：清空缓存以便验证不同环境。 */
    static void resetForTest() {
        cached = null;
    }
}
