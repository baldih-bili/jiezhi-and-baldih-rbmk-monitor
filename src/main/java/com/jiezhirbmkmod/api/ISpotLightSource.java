package com.jiezhirbmkmod.api;

import com.jiezhirbmkmod.client.render.LightType;
import net.minecraft.util.math.Vec3d;

/**
 * 第三方光源接入接口。任何方块实体实现它，就会被 {@code AlarmSpotlights} 自动收进
 * 屏幕空间光照，变成着色器里的一路光源，<b>不用改本模组其它任何代码</b>。
 *
 * <h3>最小实现示例</h3>
 * <pre>
 * public class TileNeonSign extends TileEntity implements ISpotLightSource {
 *     public Vec3d getLightPos()   { return new Vec3d(pos.getX()+0.5, pos.getY()+0.5, pos.getZ()+0.5); }
 *     public int   getLightColor() { return 0xFF8822; }
 *     public float getLightRange() { return 8.0F; }
 *     public LightType getLightType() { return LightType.POINT; }
 * }
 * </pre>
 *
 * <h3>类型语义</h3>
 * <ul>
 *   <li>{@link LightType#POINT} —— 全向点光：不做锥体判定，光往所有方向按距离衰减，
 *       这是第三方最常用的选择。</li>
 *   <li>{@code POST / BRACKET / PENDANT} —— 这三种是<b>本模组旋转警示灯</b>专用的定向光，
 *       要有灯轴朝向才能算光束方向。第三方没有灯轴概念时不要返回它们，
 *       否则光束方向会退化成占位向量、照歪。</li>
 * </ul>
 *
 * <p>为了兼容早期接入方，{@code FLOOR / WALL / CEILING / SIGN} 这几个旧名字
 * 仍然可用，它们只是指向上面四种形态的别名。</p>
 */
public interface ISpotLightSource {

    /** 光源中心位置（世界坐标，通常是方块中心 +0.5） */
    Vec3d getLightPos();

    /** 光源颜色（0xRRGGBB，不含 alpha；全 0 = 无可见光，会被跳过） */
    int getLightColor();

    /** 光源射程（格） */
    float getLightRange();

    /** 光源类型：决定它是点光还是定向光（{@link LightType#SIGN} 即点光） */
    LightType getLightType();
}
