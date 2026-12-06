package com.jiezhirbmkmod.client.render;

import net.minecraft.util.math.Vec3d;

/**
 * 光源的发光形态。本模组把「灯轴朝哪」翻译成四种光学行为，
 * 光照收集器和着色器都只认这一个对象，不再各自判断安装方向。
 *
 * <table border="1">
 *   <tr><th>形态</th><th>判定</th><th>半角（内/外）</th><th>射程</th></tr>
 *   <tr><td>{@link #POST}</td><td>灯轴朝上（贴地）</td><td>33° / 54°</td><td>9 格</td></tr>
 *   <tr><td>{@link #BRACKET}</td><td>灯轴水平（贴墙）</td><td>16° / 48°</td><td>11 格</td></tr>
 *   <tr><td>{@link #PENDANT}</td><td>灯轴朝下（吊顶）</td><td>43° / 72°</td><td>10 格</td></tr>
 *   <tr><td>{@link #POINT}</td><td>无轴的指示牌 / 泛光</td><td>全向</td><td>由光源自己给</td></tr>
 * </table>
 *
 * <p>半角在这里写成角度、构造时一次性换算成 cos 存起来：着色器做锥体判定用的是
 * {@code dot} 出来的 cos 值，每像素再算一次反余弦太浪费。</p>
 */
public enum LightType {

    /** 贴地立杆：对扫两束，照亮灯脚附近的地面 */
    POST(33.0F, 54.0F, 9.0F, "立杆"),
    /** 贴墙支架：单束贴墙扫，锥角最窄，不把整面墙糊成一片 */
    BRACKET(16.0F, 48.0F, 11.0F, "挂壁"),
    /** 吊顶垂挂：单束向下，锥角最宽 */
    PENDANT(43.0F, 72.0F, 10.0F, "吊装"),
    /**
     * 全向点光：没有锥轴，往所有方向按距离衰减。
     *
     * <p>内/外角写成 0°/180° 只是"覆盖整个球面"的占位语义；着色器里真正的判定看
     * {@link #omni()} 标志，把锥体项插成 1。不能拿 cos(180°)=-1 直接去做
     * {@code smoothstep}，否则正对光源的中心像素只会得到一半亮度。</p>
     */
    POINT(0.0F, 180.0F, 8.0F, "点光");

    /** 保留的兼容别名，供已接入的第三方代码与旧存档字段继续使用。 */
    public static final LightType FLOOR = POST;
    /** 兼容别名 */
    public static final LightType WALL = BRACKET;
    /** 兼容别名 */
    public static final LightType CEILING = PENDANT;
    /** 兼容别名 */
    public static final LightType SIGN = POINT;

    /** 灯轴 y 分量超过它算朝上，低于它的负数算朝下，其余算水平。 */
    private static final double AXIS_Y_GATE = 0.5D;

    private final float cosInner;
    private final float cosOuter;
    private final float range;
    private final String label;

    LightType(float innerDeg, float outerDeg, float range, String label) {
        this.cosInner = (float) Math.cos(Math.toRadians(innerDeg));
        this.cosOuter = (float) Math.cos(Math.toRadians(outerDeg));
        this.range = range;
        this.label = label;
    }

    /** 日志里显示的短名 */
    public String label() {
        return this.label;
    }

    /** 内锥半角 cos，满亮边界 */
    public float cosInner() {
        return this.cosInner;
    }

    /** 外锥半角 cos，渐隐到零的边界 */
    public float cosOuter() {
        return this.cosOuter;
    }

    /** 默认射程（格）；点光形态下由光源自身覆盖 */
    public float range() {
        return this.range;
    }

    /**
     * 由灯口朝外的单位向量判形态。
     *
     * @param axis 灯轴；传 null 时按水平处理（最保守的窄锥单束）
     */
    public static LightType classify(Vec3d axis) {
        double y = axis == null ? 0.0D : axis.y;
        if (y > AXIS_Y_GATE) {
            return POST;
        }
        if (y < -AXIS_Y_GATE) {
            return PENDANT;
        }
        return BRACKET;
    }

    /** 是否贴墙安装 */
    public boolean wallMounted() {
        return this == BRACKET;
    }

    /** 是否全向点光（无锥体判定） */
    public boolean omni() {
        return this == POINT;
    }

    /** 一盏灯本帧发几条光束：立杆两条对扫，其余一条。 */
    public int beamCount() {
        return this == POST ? 2 : 1;
    }
}
