package com.jiezhirbmkmod.client.render;

import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

/**
 * 光束几何的唯一计算入口。灯壳渲染、体积光、屏幕空间光照三处都从这里取方向，
 * 免得同一盏灯在三个地方算出三条不一致的光斑。
 *
 * <p>三种安装姿态各走一支：立杆在水平面里旋转并略微下压；吊顶沿灯轴笔直向下；
 * 挂壁在墙面上画一个完整的圆。没有把这些塞进一个通用公式再加补丁——
 * 那样每次调一个姿态都会把另外两个带歪。</p>
 */
public final class AlarmBeam {

    /** 光束起点沿灯轴推出方块中心的距离 */
    static final double BEAM_ORIGIN_Y = 0.5D;
    /** 立杆光束相对水平面的下倾角 */
    private static final double BEAM_PITCH = -5.0D;
    /** 立杆光束额外下压，让光几格内落到地面 */
    static final double BEAM_DROP = 0.20D;
    /** 吊顶灯不做径向扫动 */
    static final double CEILING_RADIAL = 0.0D;
    /** 墙面圆用的"向下"切线 */
    private static final Vec3d WALL_DOWN = new Vec3d(0.0D, -1.0D, 0.0D);

    private AlarmBeam() {
    }

    /** 返回一个与 axis 垂直的单位向量。 */
    public static Vec3d perpendicular(Vec3d axis) {
        Vec3d ref = Math.abs(axis.y) < 0.9D ? new Vec3d(0, 1, 0) : new Vec3d(1, 0, 0);
        Vec3d p = axis.crossProduct(ref);
        double len = p.length();
        return len < 1.0E-6D ? new Vec3d(1, 0, 0) : p.scale(1.0D / len);
    }

    /** 径向平面里的单位方向：{@code u*cos + v*sin}。 */
    public static Vec3d radialUnit(Vec3d u, Vec3d v, double angleDeg) {
        double spin = Math.toRadians(angleDeg);
        return u.scale(Math.cos(spin)).add(v.scale(Math.sin(spin)));
    }

    /** 取水平分量并归一化；退化时回退到 (0,0,1)。 */
    public static Vec3d horizontal(Vec3d v) {
        Vec3d flat = new Vec3d(v.x, 0.0D, v.z);
        double len = flat.length();
        if (len < 1.0E-6D) {
            return new Vec3d(0.0D, 0.0D, 1.0D);
        }
        return flat.scale(1.0D / len);
    }

    /** 世界坐标下的光束起点：方块中心沿灯轴推出一点。 */
    public static Vec3d beamMouth(BlockPos pos, Vec3d axis) {
        return new Vec3d(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D)
                .add(axis.scale(BEAM_ORIGIN_Y));
    }

    /** 世界坐标下的单位光束方向。 */
    public static Vec3d beamWorldDir(Vec3d axis, Vec3d u, Vec3d v, double angleDeg) {
        LightType type = LightType.classify(axis);
        Vec3d radial = radialUnit(u, v, angleDeg);
        if (type == LightType.BRACKET) {
            // 贴墙整圆：圆心落在灯口平面，sin 让光斑上下扫。
            // 这里不能加向下偏移，否则光斑只会在圆的下半圈跑。
            Vec3d n = horizontal(axis);
            Vec3d t = horizontal(u);
            double ang = Math.toRadians(angleDeg);
            double radius = 0.5D;
            double seep = 0.2D;
            Vec3d targetOnWall = t.scale(radius * Math.cos(ang))
                    .add(WALL_DOWN.scale(radius * Math.sin(ang)));
            return targetOnWall.subtract(n.scale(seep)).normalize();
        }
        if (type == LightType.PENDANT) {
            return axis.add(radial.scale(CEILING_RADIAL)).normalize();
        }
        double pitch = Math.toRadians(BEAM_PITCH);
        Vec3d dir = radial.scale(Math.cos(pitch)).add(axis.scale(Math.sin(pitch)));
        return new Vec3d(dir.x, dir.y - BEAM_DROP, dir.z).normalize();
    }
}
