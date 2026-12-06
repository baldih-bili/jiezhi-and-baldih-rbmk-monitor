package com.jiezhirbmkmod.client.render;

import com.jiezhirbmkmod.block.BlockAlarmLight;
import com.jiezhirbmkmod.block.TileAlarmLight;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.opengl.GL11;

/**
 * 旋转警示灯的渲染器（v17.7：整段换回原版 jiezhimod 5.6）——
 * 底座 + 旋转灯芯 + 圆灯罩，<b>全部现画几何，零贴图</b>。
 *
 * <h3>为什么不给方块贴图</h3>
 * 16×16 的像素材质画圆只能得到锯齿圈，而需求是「完美的圆」。所以这里<b>全部现画几何</b>：
 * 圆柱按 {@link #SIDES} 边形细分，{@link #SIDES}=48 时一格宽度上是 48 段，
 * 肉眼已经完全看不出折线。
 *
 * <h3>光效去哪儿了</h3>
 * 1.12.2 的原版方块光只有亮度、没有颜色，所以「一束光扫过墙面、把墙照出颜色」
 * 不可能靠 {@code getLightValue} 做出来。真正的光照由屏幕空间聚光灯
 * （{@code DepthDebugPass} + {@code AlarmSpotlights}）负责，
 * 方向唯一来源是 {@link AlarmBeam#beamWorldDir}。本类只负责画出灯的外壳、反光板与灯罩 ——
 * 光柱、光斑贴片全部不再画（和 SSS 叠在一起会出现「柔和光照 + 一圈生硬红圈」）。
 *
 * <h3>朝向怎么处理</h3>
 * 不依赖 {@code GlStateManager.rotate} 的欧拉角顺序，而是先算一组正交基
 * （灯轴 {@code axis} + 两个径向 {@code u / v}），所有局部坐标一律
 * {@code world = axis*y + u*x + v*z} 变换。反光板和光锥共用同一组基，
 * 不会出现「锥体朝东、影子朝西」这种对不上的情况，六个安装方向也不需要六段矩阵代码。
 */
@SideOnly(Side.CLIENT)
public class RenderAlarmLight extends TileEntitySpecialRenderer<TileAlarmLight> {

    /** 圆周细分段数。32 已经看不出多边形，48 更稳（一格 48 段） */
    private static final int SIDES = 48;

    private static final int BASE_RGB = 0x2E3338;
    private static final int RIM_RGB = 0x4A525A;

    @Override
    public void render(TileAlarmLight te, double x, double y, double z, float partialTicks,
                       int destroyStage, float alpha) {
        if (te == null || te.getWorld() == null) {
            return;
        }
        // 破坏进度期间方块本体是 INVISIBLE，再画外壳会看到"半透明灯罩悬在空中"
        if (destroyStage >= 0) {
            return;
        }
        IBlockState state = te.getWorld().getBlockState(te.getPos());
        if (!(state.getBlock() instanceof BlockAlarmLight)) {
            return;
        }
        EnumFacing facing = state.getValue(BlockAlarmLight.FACING);
        boolean on = state.getValue(BlockAlarmLight.ON).booleanValue();
        // ★ v18.7.0（对齐 DFC 5.7.1）：灭灯停转 —— 关灯时灯片固定在 0°，
        //   不再空转（旧版无论开关都算角度，罩子里有东西慢慢转，很滑稽）。
        float angle = on ? te.angleDeg(partialTicks) : 0.0F;
        int rgb = te.getColor() & 0xFFFFFF;

        // 正交基：axis = 灯口朝外；u / v 是垂直于轴的两个径向
        Vec3i n = facing.getDirectionVec();
        Vec3d axis = new Vec3d(n.getX(), n.getY(), n.getZ());
        Vec3d u = AlarmBeam.perpendicular(axis);
        Vec3d v = axis.crossProduct(u);

        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();

        boolean cullWasOn = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        // 光照开关也要原样还回去：TESR 通常跑在 disableLighting 状态，
        // 无条件 enableLighting 会让后面渲染的东西突然变暗（或变亮）
        boolean lightingWasOn = GL11.glIsEnabled(GL11.GL_LIGHTING);
        // ★ v17.8：混合与贴图状态同样要还。原来无条件 disableBlend()，
        //   如果这一帧先渲染了粒子/光晕（blend 开着）再轮到灯，出来之后 blend 被关掉，
        //   后面的东西就整片变成不透明 —— 表现是"走过一盏灯，粒子突然不透明了"。
        boolean blendWasOn = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean textureWasOn = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);

        GlStateManager.pushMatrix();
        // ★ 整个绘制段包兜底，还原全部搬进 finally：原来还原代码是顺序写的，
        //   半路抛异常会同时漏掉两件事 —— GL 状态回不来，以及异常沿渲染管线
        //   冒上去把客户端带走（"一开光影立刻黑屏"最典型的形态：TESR 在光影的
        //   shadow pass 里也会被调，几何状态被别人的 program 接管后随时可能
        //   出幺蛾子）。catch 里复位可能停在 begin/draw 之间的共享 BufferBuilder，
        //   异常只记一次。
        try {

            GlStateManager.translate(x + 0.5D, y + 0.5D, z + 0.5D);
            GlStateManager.disableTexture2D();
            GlStateManager.disableLighting();
            GlStateManager.enableBlend();
            GlStateManager.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA,
                    GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            GlStateManager.disableCull();

            // ★ v18.7.0（对齐 DFC 5.7.x 定稿）：厚重底座 + 内嵌灯芯 + 单片对称旋转灯片。
            //   灯片关于轴心对称、扁面朝外、灭灯停转；外罩缩小并降到 alpha 0.10，
            //   不再是一层糊满颜色的玻璃桶。关灯时所有实体照画，是完整的一台机器。

            // ---------- 1) 厚重底座（高 0.2 / 半径 0.40，关灯也画） ----------
            // 局部 y=-0.5 是方块底面，0.2 高的底座占 -0.50..-0.30
            buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            cylinder(buf, axis, u, v, -0.50D, -0.30D, 0.40D, 0.40D, BASE_RGB, 1.0F, true, false);
            // 顶沿一圈略亮的倒角（只画侧壁、不封盖，比顶面低 0.01 避免 z-fighting）
            cylinder(buf, axis, u, v, -0.34D, -0.31D, 0.415D, 0.415D, RIM_RGB, 1.0F, false, false);
            tess.draw();

            // ---------- 2) 灯芯（半径 0.16 / 高 0.12，坐在底座上） ----------
            // 满亮度直接体现为颜色（TESR 走 disableLighting + POSITION_COLOR，
            // lightmap 不参与调制）：开灯 = 灯色冲白 25%，关灯 = 0x333333。
            int core = on ? mix(rgb, 0xFFFFFF, 0.25F) : 0x333333;
            buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            cylinder(buf, axis, u, v, -0.30D, -0.18D, 0.16D, 0.16D, core, 1.0F, true, false);
            tess.draw();

            // ---------- 3) 单片旋转灯片（厚 0.05、关于轴心对称、扁面朝外） ----------
            // +90° 让灯片的扁面正对光射出的方向（径向），长边横在切向 ——
            // 转起来是"一片挡板在扫"，不是"一根棍在晃"。关灯也画（深灰实体）。
            buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            blade(buf, axis, u, v, Math.toRadians(angle + 90.0D), on ? rgb : 0x5A6068, on);
            tess.draw();

            // ---------- 4) 灯罩（缩小 + alpha 0.10，只有罩子不写深度） ----------
            GlStateManager.depthMask(false);
            float glassAlpha = 0.10F;
            int glass = on ? mix(rgb, 0xFFFFFF, 0.62F) : 0xB8C2CC;
            buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
            cylinder(buf, axis, u, v, -0.32D, 0.02D, 0.30D, 0.27D, glass, glassAlpha, true, false);
            // 顶盖：一圈略亮的边，让"圆"的轮廓在亮处也看得见
            cylinder(buf, axis, u, v, 0.02D, 0.045D, 0.27D, 0.22D, mix(glass, 0xFFFFFF, 0.35F),
                    glassAlpha + 0.05F, true, false);
            tess.draw();

            // ---------- 5) 3D 体积光柱：已废弃 ----------
            // 真实警示灯在空气里看不到光束（没开光影体积雾时），光只出现在被打亮的表面上。

        }
        catch (Throwable t) {
            RenderAlarmLight.recoverAfterRenderError(t);
        }
        finally {
            GlStateManager.popMatrix();


            // 恢复
            GlStateManager.depthMask(depthMask);
            if (cullWasOn) {
                GlStateManager.enableCull();
            } else {
                GlStateManager.disableCull();
            }
            if (blendWasOn) {
                GlStateManager.enableBlend();
            } else {
                GlStateManager.disableBlend();
            }
            if (lightingWasOn) {
                GlStateManager.enableLighting();
            } else {
                GlStateManager.disableLighting();
            }
            if (textureWasOn) {
                GlStateManager.enableTexture2D();
            } else {
                GlStateManager.disableTexture2D();
            }
            // 顶点色画完必须把全局颜色拨回白色：TESR 之后紧跟着的是方块/实体渲染，
            // 留着最后一盏灯的颜色会让后面的东西整片染色（灯是红的，后面的机器也发红）
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        }

    }


    /** TESR 异常只报一次，否则每个灯每帧一条日志 */
    private static boolean renderErrorLogged;

    /**
     * 灯壳渲染出错后的现场恢复（同 {@code AlarmLightVolume#recoverAfterRenderError}）：
     * 复位可能停在 begin/draw 之间的共享 {@code BufferBuilder} —— 不复位的话，
     * 之后任何一次 begin() 都会 IllegalStateException，一个灯的错扩大成整帧的错。
     * 异常沿 TESR 冒出去同样会把客户端带走，所以这里兜，跟渲染事件的兜底是一个道理。
     */
    private static void recoverAfterRenderError(Throwable t) {
        try {
            Tessellator.getInstance().getBuffer().reset();
        }
        catch (Throwable ignored) {
            // 连 reset 都救不了就到此为止：finally 里的 GL 状态还原仍然会跑
        }
        if (!renderErrorLogged) {
            renderErrorLogged = true;
            com.jiezhirbmkmod.RbmkMonitorMod.warn(
                    "[灯壳] 报警灯 TESR 渲染出错，本盏跳过（只报一次）：{}", t.toString());
        }
    }

    // ==================== 几何 ====================

    /** 局部 (x, y, z) → 世界偏移；y 沿灯轴，x/z 是径向 */
    private static Vec3d local(Vec3d axis, Vec3d u, Vec3d v, double lx, double ly, double lz) {
        return new Vec3d(
                axis.x * ly + u.x * lx + v.x * lz,
                axis.y * ly + u.y * lx + v.y * lz,
                axis.z * ly + u.z * lx + v.z * lz);
    }

    private static void vertex(BufferBuilder buf, Vec3d axis, Vec3d u, Vec3d v,
                               double lx, double ly, double lz, int rgb, float a) {
        Vec3d p = local(axis, u, v, lx, ly, lz);
        buf.pos(p.x, p.y, p.z)
                .color(((rgb >> 16) & 0xFF) / 255.0F, ((rgb >> 8) & 0xFF) / 255.0F,
                        (rgb & 0xFF) / 255.0F, a)
                .endVertex();
    }

    /** 圆台侧面（r0→r1），可选上下盖 */
    private static void cylinder(BufferBuilder buf, Vec3d axis, Vec3d u, Vec3d v,
                                 double y0, double y1, double r0, double r1,
                                 int rgb, float a, boolean capTop, boolean capBottom) {
        for (int i = 0; i < SIDES; i++) {
            double a0 = Math.PI * 2.0D * i / SIDES;
            double a1 = Math.PI * 2.0D * (i + 1) / SIDES;
            double x0 = Math.cos(a0);
            double z0 = Math.sin(a0);
            double x1 = Math.cos(a1);
            double z1 = Math.sin(a1);
            vertex(buf, axis, u, v, x0 * r0, y0, z0 * r0, rgb, a);
            vertex(buf, axis, u, v, x1 * r0, y0, z1 * r0, rgb, a);
            vertex(buf, axis, u, v, x1 * r1, y1, z1 * r1, rgb, a);
            vertex(buf, axis, u, v, x0 * r1, y1, z0 * r1, rgb, a);
        }
        if (capTop) {
            cap(buf, axis, u, v, y1, r1, rgb, a);
        }
        if (capBottom) {
            cap(buf, axis, u, v, y0, r0, rgb, a);
        }
    }

    /** 圆面（扇形拼） */
    private static void cap(BufferBuilder buf, Vec3d axis, Vec3d u, Vec3d v,
                            double y, double r, int rgb, float a) {
        for (int i = 0; i < SIDES; i++) {
            double a0 = Math.PI * 2.0D * i / SIDES;
            double a1 = Math.PI * 2.0D * (i + 1) / SIDES;
            vertex(buf, axis, u, v, 0, y, 0, rgb, a);
            vertex(buf, axis, u, v, Math.cos(a0) * r, y, Math.sin(a0) * r, rgb, a);
            vertex(buf, axis, u, v, Math.cos(a1) * r, y, Math.sin(a1) * r, rgb, a);
            vertex(buf, axis, u, v, 0, y, 0, rgb, a);
        }
    }

    /**
     * 灯罩里唯一的旋转灯片（v18.7.0 对齐 DFC 5.7.1）：关于轴心对称的厚长条。
     *
     * <p>单臂版本会让整盏灯的视觉重心偏到一边，看着像"模型偏移了"；
     * 对称长条的几何中心严格落在灯轴上 ⇒ 无论转到哪个角度都居中。
     * 轴向 {@code -0.19..-0.03}（高 0.16，底边埋进灯芯 0.01）、厚 0.05、切向 ±0.245。</p>
     *
     * @param rad 当前转角（弧度），绕灯轴；渲染时额外 +90° 让扁面朝外
     * @param lit 开灯时亮面冲白、边缘压暗；关灯时整体压暗 —— 灭灯也看得见罩里有东西
     */
    private static void blade(BufferBuilder buf, Vec3d axis, Vec3d u, Vec3d v,
                              double rad, int rgb, boolean lit) {
        double cs = Math.cos(rad);
        double sn = Math.sin(rad);
        // 关于轴心对称：长边（切向）两端 ±0.245，顶边 ±0.205
        double rInBot = -0.245D;
        double rOutBot = 0.245D;
        double rInTop = -0.205D;
        double rOutTop = 0.205D;
        double yLow = -0.19D;   // 埋 0.01 进灯芯，避免与灯芯顶面共面 z-fighting
        double yHigh = -0.03D;
        double ht = 0.025D;     // 半厚 → 整片厚 0.05

        int face = lit ? mix(rgb, 0xFFFFFF, 0.30F) : mix(rgb, 0x000000, 0.10F);
        int edge = lit ? mix(rgb, 0x000000, 0.25F) : mix(rgb, 0x000000, 0.35F);

        // 8 个角：(径向, 轴向, 厚度)
        double[][] p = {
                {rInBot, yLow, -ht}, {rOutBot, yLow, -ht}, {rOutTop, yHigh, -ht}, {rInTop, yHigh, -ht},
                {rInBot, yLow, ht}, {rOutBot, yLow, ht}, {rOutTop, yHigh, ht}, {rInTop, yHigh, ht}
        };
        quad(buf, axis, u, v, cs, sn, p[0], p[1], p[2], p[3], face);  // 正面
        quad(buf, axis, u, v, cs, sn, p[4], p[5], p[6], p[7], face);  // 背面
        quad(buf, axis, u, v, cs, sn, p[0], p[1], p[5], p[4], edge);  // 底边
        quad(buf, axis, u, v, cs, sn, p[3], p[2], p[6], p[7], edge);  // 顶边
        quad(buf, axis, u, v, cs, sn, p[0], p[3], p[7], p[4], edge);  // 内侧
        quad(buf, axis, u, v, cs, sn, p[1], p[2], p[6], p[5], edge);  // 外缘
    }

    /** 灯片上的一个面（四个角按顺序给，双面渲染所以绕序无所谓） */
    private static void quad(BufferBuilder buf, Vec3d axis, Vec3d u, Vec3d v,
                             double cs, double sn, double[] a, double[] b, double[] c, double[] d,
                             int rgb) {
        bladeVertex(buf, axis, u, v, cs, sn, a[0], a[1], a[2], rgb);
        bladeVertex(buf, axis, u, v, cs, sn, b[0], b[1], b[2], rgb);
        bladeVertex(buf, axis, u, v, cs, sn, c[0], c[1], c[2], rgb);
        bladeVertex(buf, axis, u, v, cs, sn, d[0], d[1], d[2], rgb);
    }

    /**
     * 灯片的局部坐标换算：径向 = {@code (cos, 0, sin)}、厚度 = {@code (-sin, 0, cos)}，
     * 都落在灯轴的两个径向基 {@code u/v} 张成的平面里。
     */
    private static void bladeVertex(BufferBuilder buf, Vec3d axis, Vec3d u, Vec3d v,
                                    double cs, double sn, double rr, double yy, double tt,
                                    int rgb) {
        double lx = rr * cs - tt * sn;
        double lz = rr * sn + tt * cs;
        vertex(buf, axis, u, v, lx, yy, lz, rgb, 1.0F);
    }

    /** 两个颜色按 t 混合（t=0 全 a，t=1 全 b） */
    private static int mix(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF;
        int ag = (a >> 8) & 0xFF;
        int ab = a & 0xFF;
        int br = (b >> 16) & 0xFF;
        int bg = (b >> 8) & 0xFF;
        int bb = b & 0xFF;
        int r = (int) (ar + (br - ar) * t);
        int g = (int) (ag + (bg - ag) * t);
        int bl = (int) (ab + (bb - ab) * t);
        return (r << 16) | (g << 8) | bl;
    }
}
