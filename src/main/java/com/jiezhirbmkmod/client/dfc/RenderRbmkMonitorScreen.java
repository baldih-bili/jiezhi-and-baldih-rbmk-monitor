package com.jiezhirbmkmod.client.dfc;

import com.jiezhirbmkmod.block.BlockRbmkCustomScreen;
import com.jiezhirbmkmod.block.BlockRbmkGraph;
import com.jiezhirbmkmod.block.BlockRbmkMonitor;
import com.jiezhirbmkmod.block.BlockRbmkScreen;
import com.jiezhirbmkmod.block.RealPower;
import com.jiezhirbmkmod.block.TileRbmkMonitorScreen;
import com.jiezhirbmkmod.client.dfc.RbmkScreenCanvas;
import com.jiezhirbmkmod.dfc.ScreenStructure;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(value=Side.CLIENT)
public class RenderRbmkMonitorScreen
extends TileEntitySpecialRenderer<TileRbmkMonitorScreen> {
    private static final int C_BACK = -12893880;
    private static final int C_FRAME = -11116953;
    private static final int C_FRAME_DARK = -14012619;
    private static final int C_ARM = -13551811;
    private static final int C_MOUNT = -12235693;
    private static final int C_HINGE = -10787988;
    private static final float HW = 2.0f;
    private static final float HH = 1.5f;
    private static final float T = 0.075f;
    private static final float BEZEL = 0.1f;
    private static final float GAP = 0.012f;

    public void render(TileRbmkMonitorScreen te, double x, double y, double z, float partialTicks, int destroyStage, float alpha) {
        // v18.5.1 渲染前实体有效性检查：拆掉/区块卸载/被炸毁的屏一律不画，
        // 「始终关闭」模式下也不会再走到这里之后才 NPE。
        if (te == null || te.isInvalid() || !te.hasWorld() || te.getWorld() == null) {
            return;
        }
        // v18.5 拼接从属：合并期间不渲染、不建画布，整面墙由主控一次画出
        if (te.isMergeSlave()) {
            return;
        }
        // v18.5.1 渲染距离剔除：-1/0 = 关闭（不做距离判断）；
        // 16/32/48/64 = 超过该格数直接不画（视锥由 MC 依据 renderBoundingBox 处理）
        if (!com.jiezhirbmkmod.client.ClientScreenSettings.isUnlimited()) {
            int maxDist = com.jiezhirbmkmod.client.ClientScreenSettings.maxRenderDistance;
            net.minecraft.entity.Entity view = net.minecraft.client.Minecraft.getMinecraft().getRenderViewEntity();
            if (view != null) {
                double dx = view.posX - ((double) te.getPos().getX() + 0.5D);
                double dy = view.posY - ((double) te.getPos().getY() + 0.5D);
                double dz = view.posZ - ((double) te.getPos().getZ() + 0.5D);
                if (dx * dx + dy * dy + dz * dz > (double) maxDist * (double) maxDist) {
                    return;
                }
            }
        }
        IBlockState state = te.getWorld().getBlockState(te.getPos());
        if (!(state.getBlock() instanceof BlockRbmkScreen)) {
            return;
        }
        RbmkScreenCanvas canvas = te.canvas();
        // v18.5 画布随矩阵尺寸重建（未合并时回到 1×1，即 768×576）
        canvas.resize(te.isMerged() ? te.getMergeCols() : 1,
                      te.isMerged() ? te.getMergeRows() : 1);
        // v18.0 修订：真实屏断电不再"什么都不画"。旧版直接 return，玩家
        // 只看到一块空面板，分不清"还没通电"和"刚才断电了"。现在黑屏 +
        // 提示文字（与待机画面的"待机 POWER"一眼可分），外壳/面板照常
        // 画 —— 物理机身还在，只是屏幕黑了。
        boolean realOff = te.isRealScreen() && te.getRealPowerState() != RealPower.ON;
        if (realOff) {
            boolean curve = state.getBlock() instanceof BlockRbmkGraph
                    || te instanceof com.jiezhirbmkmod.block.TileRbmkCycleScreen;
            canvas.renderRealPowerOff(curve);
            canvas.uploadIfDirty(System.currentTimeMillis());
        } else {
            boolean powered = te.isPowered();
            Block ctrl = state.getBlock();
            int page = 1;
            // v18.0 轮播屏：页号由 Tile 的 currentPage 决定（1=总览/2=热图/4=曲线）
            if (te instanceof com.jiezhirbmkmod.block.TileRbmkCycleScreen) {
                page = ((com.jiezhirbmkmod.block.TileRbmkCycleScreen)te).pageForRender();
            } else if (ctrl instanceof BlockRbmkCustomScreen) {
                page = 3;
            } else if (ctrl instanceof BlockRbmkGraph) {
                page = 4;
            } else if (ctrl instanceof BlockRbmkMonitor) {
                page = 2;
            } else if (ctrl instanceof com.jiezhirbmkmod.block.BlockRbmkTermScreen) {
                page = 5;
            }
            if (te instanceof com.jiezhirbmkmod.block.TileRbmkTermScreen) {
                canvas.setTermLines(((com.jiezhirbmkmod.block.TileRbmkTermScreen)te).termSnapshot());
            }
            canvas.setMainStepMs(te.getRefreshMs());
            canvas.setAlert(te.getAlertLevel(), te.getAlertReason());
            // v18.2 显示设置同步（亮度/主题/曲线对比/对数）
            canvas.displayBrightness = te.getDisplayBrightness();
            canvas.displayTheme = te.getDisplayTheme();
            canvas.graphCompare = te.isGraphCompare();
            canvas.graphLogScale = te.isGraphLogScale();
            // v18.2 自定义页布局同步（自定义屏才有；其他屏恒 null → 固定排布路径不涉）
            canvas.customLayout = te instanceof com.jiezhirbmkmod.block.TileCustomScreen
                    ? ((com.jiezhirbmkmod.block.TileCustomScreen) te).getLayout() : null;
            canvas.render(powered ? te.clientBootElapsedMs() : -1L, powered, te.getData(), te.getEvents(), page, powered ? te.clientFaultElapsedMs() : -1L);
            canvas.uploadIfDirty(System.currentTimeMillis());
        }
        EnumFacing facing = (EnumFacing)state.getValue(BlockRbmkScreen.FACING);
        float tilt = ScreenStructure.tiltDegrees(te.getTilt());
        double[] anchor = ScreenStructure.anchor(facing);
        GlStateManager.pushMatrix();
        GlStateManager.pushAttrib();
        GlStateManager.translate((double)(x + anchor[0]), (double)(y + anchor[1]), (double)(z + anchor[2]));
        GlStateManager.rotate((float)ScreenStructure.yawOf(facing), (float)0.0f, (float)1.0f, (float)0.0f);
        float push = 1.5f * (float)Math.sin(Math.toRadians(tilt));
        GlStateManager.translate((float)0.0f, (float)0.0f, (float)(-push));
        int cols = te.isMerged() ? te.getMergeCols() : 1;
        int rows = te.isMerged() ? te.getMergeRows() : 1;
        float halfW = 2.0f * cols;
        float halfH = 1.5f * rows;
        if (te.isMerged()) {
            // 主控在左上角：把绘制原点挪到整面墙的中心
            GlStateManager.translate((float)((cols - 1) * 2), (float)(-(rows - 1) * 1.5), (float)0.0f);
            // 整面墙只留一个吊架，挂在顶边中点
            GlStateManager.translate((float)0.0f, (float)(halfH - 1.5f), (float)0.0f);
            this.drawHanger();
            GlStateManager.translate((float)0.0f, (float)-(halfH - 1.5f), (float)0.0f);
        } else {
            this.drawHanger();
        }
        GlStateManager.translate((float)0.0f, (float)halfH, (float)0.0f);
        GlStateManager.rotate((float)(-tilt), (float)1.0f, (float)0.0f, (float)0.0f);
        GlStateManager.translate((float)0.0f, (float)-halfH, (float)0.0f);
        this.drawShell(halfW, halfH);
        this.drawPanel(canvas, halfW, halfH, te.isMerged());
        GlStateManager.popAttrib();
        GlStateManager.popMatrix();
    }

    private void drawHanger() {
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.disableBlend();
        buf.begin(7, DefaultVertexFormats.POSITION_COLOR);
        RenderRbmkMonitorScreen.box(buf, -1.35f, 1.42f, -0.22f, 1.35f, 1.6f, 0.3f, -10787988);
        RenderRbmkMonitorScreen.box(buf, -1.48f, 1.44f, -0.16f, -1.28f, 1.7f, 0.22f, -12235693);
        RenderRbmkMonitorScreen.box(buf, 1.28f, 1.44f, -0.16f, 1.48f, 1.7f, 0.22f, -12235693);
        RenderRbmkMonitorScreen.box(buf, -1.0f, 1.58f, -0.09f, -0.88f, 1.96f, 0.09f, -13551811);
        RenderRbmkMonitorScreen.box(buf, 0.88f, 1.58f, -0.09f, 1.0f, 1.96f, 0.09f, -13551811);
        RenderRbmkMonitorScreen.box(buf, -1.5f, 1.86f, -0.28f, 1.5f, 1.96f, 0.28f, -12235693);
        RenderRbmkMonitorScreen.box(buf, -1.3f, 1.78f, -0.09f, -1.18f, 1.86f, 0.09f, -10787988);
        RenderRbmkMonitorScreen.box(buf, 1.18f, 1.78f, -0.09f, 1.3f, 1.86f, 0.09f, -10787988);
        tess.draw();
    }

    private void drawShell(float halfW, float halfH) {
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.disableBlend();
        buf.begin(7, DefaultVertexFormats.POSITION_COLOR);
        float e = 0.012f;
        float x0 = -halfW + e;
        float x1 = halfW - e;
        float y0 = -halfH + e;
        float y1 = halfH - e;
        RenderRbmkMonitorScreen.box(buf, x0 + 0.02f, y0 + 0.02f, 0.075f, x1 - 0.02f, y1 - 0.02f, 0.125f, -12893880);
        float zf = -0.085f;
        float zb = 0.075f;
        RenderRbmkMonitorScreen.box(buf, x0, y0, zf, x1, y0 + 0.1f, zb, -11116953);
        RenderRbmkMonitorScreen.box(buf, x0, y1 - 0.1f, zf, x1, y1, zb, -11116953);
        RenderRbmkMonitorScreen.box(buf, x0, y0 + 0.1f, zf, x0 + 0.1f, y1 - 0.1f, zb, -11116953);
        RenderRbmkMonitorScreen.box(buf, x1 - 0.1f, y0 + 0.1f, zf, x1, y1 - 0.1f, zb, -11116953);
        RenderRbmkMonitorScreen.box(buf, x0 + 0.1f - 0.014f, y0 + 0.1f - 0.014f, -0.071f, x1 - 0.1f + 0.014f, y1 - 0.1f + 0.014f, -0.064f, -14012619);
        tess.draw();
    }

    private void drawPanel(RbmkScreenCanvas canvas, float halfW, float halfH, boolean merged) {
        if (canvas.texture() == null) {
            return;
        }
        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        float x0 = -(halfW - 0.112f);
        float x1 = halfW - 0.112f;
        float y0 = -(halfH - 0.112f);
        float y1 = halfH - 0.112f;
        float zf = -0.078f;
        GlStateManager.enableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate((int)770, (int)771, (int)1, (int)0);
        GlStateManager.color((float)1.0f, (float)1.0f, (float)1.0f, (float)1.0f);
        // 用 GlStateManager 切活动纹理单元，不能用裸 GL13.glActiveTexture：
        // 后者不改 GlStateManager 的 activeTextureUnit 缓存，bindTexture 会查错
        // textureState 槽位而跳过绑定，面板采到旧纹理 → 屏幕纯黑。
        GlStateManager.setActiveTexture(
                net.minecraft.client.renderer.OpenGlHelper.defaultTexUnit);
        GlStateManager.bindTexture((int)canvas.texture().getGlTextureId());
        buf.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
        float ux0 = 0.0f, ux1 = 1.0f, vy0 = 0.0f, vy1 = 1.0f;
        if (!merged) {
            // 单块 4×3：沿用原来的面板 UV（留出机体边框）
            float[] uv = ScreenStructure.panelUv();
            ux0 = uv[0];
            ux1 = uv[1];
            vy0 = uv[2];
            vy1 = uv[3];
        }
        // 合并时纹理就是整面墙，UV 直接 0..1，天然无接缝
        buf.pos((double)x1, (double)y0, (double)zf).tex((double)ux1, (double)vy0).color(1.0f, 1.0f, 1.0f, 1.0f).endVertex();
        buf.pos((double)x0, (double)y0, (double)zf).tex((double)ux0, (double)vy0).color(1.0f, 1.0f, 1.0f, 1.0f).endVertex();
        buf.pos((double)x0, (double)y1, (double)zf).tex((double)ux0, (double)vy1).color(1.0f, 1.0f, 1.0f, 1.0f).endVertex();
        buf.pos((double)x1, (double)y1, (double)zf).tex((double)ux1, (double)vy1).color(1.0f, 1.0f, 1.0f, 1.0f).endVertex();
        tess.draw();
        GlStateManager.disableBlend();
        GlStateManager.enableLighting();
    }

    private static void box(BufferBuilder buf, float x0, float y0, float z0, float x1, float y1, float z1, int argb) {
        float a = (float)(argb >>> 24 & 0xFF) / 255.0f;
        float r = (float)(argb >> 16 & 0xFF) / 255.0f;
        float g = (float)(argb >> 8 & 0xFF) / 255.0f;
        float b = (float)(argb & 0xFF) / 255.0f;
        RenderRbmkMonitorScreen.v(buf, x1, y0, z0, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x0, y0, z0, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x0, y1, z0, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x1, y1, z0, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x0, y0, z1, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x1, y0, z1, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x1, y1, z1, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x0, y1, z1, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x0, y0, z0, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x0, y0, z1, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x0, y1, z1, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x0, y1, z0, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x1, y0, z1, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x1, y0, z0, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x1, y1, z0, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x1, y1, z1, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x0, y0, z1, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x1, y0, z1, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x1, y0, z0, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x0, y0, z0, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x0, y1, z0, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x1, y1, z0, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x1, y1, z1, r, g, b, a);
        RenderRbmkMonitorScreen.v(buf, x0, y1, z1, r, g, b, a);
    }

    private static void v(BufferBuilder buf, float x, float y, float z, float r, float g, float b, float a) {
        buf.pos((double)x, (double)y, (double)z).color(r, g, b, a).endVertex();
    }
}

