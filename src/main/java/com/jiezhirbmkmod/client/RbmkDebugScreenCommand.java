package com.jiezhirbmkmod.client;

import com.jiezhirbmkmod.block.ScreenMultiblock;
import com.jiezhirbmkmod.block.TileRbmkMonitorScreen;
import com.jiezhirbmkmod.client.dfc.RbmkScreenCanvas;
import com.jiezhirbmkmod.dfc.GraphHistory;
import java.util.List;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * 屏幕黑屏诊断命令（客户端）：对准屏幕执行 /rbmkdebugscreen，把 canvas 的
 * 内部状态打到聊天栏，一次定位是哪一环断掉（TE / 主控查找 / canvas 尺寸 /
 * 纹理上传 / 像素内容）。这是只读诊断，不改任何状态。
 */
@SideOnly(Side.CLIENT)
public class RbmkDebugScreenCommand extends CommandBase {

    @Override
    public String getName() {
        return "rbmkdebugscreen";
    }

    @Override
    public String getUsage(ICommandSender sender) {
        return "/rbmkdebugscreen — 对准屏幕打印渲染诊断信息";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args)
            throws CommandException {
        EntityPlayer player = Minecraft.getMinecraft().player;
        if (player == null) {
            return;
        }
        World w = player.world;
        RayTraceResult hit = player.rayTrace(32.0D, 1.0F);
        BlockPos p = hit != null && hit.typeOfHit == RayTraceResult.Type.BLOCK
                ? hit.getBlockPos() : null;
        say(player, "=== RBMK screen debug ===");
        if (p == null) {
            say(player, "aim: NO BLOCK");
            return;
        }
        say(player, "aim block: " + p + " state=" + (w.getBlockState(p).getBlock() != null
                ? w.getBlockState(p).getBlock().getRegistryName() : "null"));
        TileRbmkMonitorScreen te = findScreen(w, p);
        if (te == null) {
            say(player, "controller: NOT FOUND");
            return;
        }
        say(player, "controller: " + te.getPos()
                + " invalid=" + te.isInvalid()
                + " isSlave=" + te.isMergeSlave()
                + " isMerged=" + te.isMerged()
                + " mergeId=" + te.getMergeId());
        say(player, "powered(field)=" + te.isPowered()
                + " realState=" + te.getRealPowerState()
                + " realOff=" + (te.isRealScreen() && te.getRealPowerState()
                        != com.jiezhirbmkmod.block.RealPower.ON));
        IBlockState st = w.getBlockState(te.getPos());
        say(player, "blockstate POWERED=" + st.getValue(com.jiezhirbmkmod.block.BlockRbmkScreen.POWERED));

        RbmkScreenCanvas canvas = null;
        try {
            canvas = te.canvas();
        } catch (Throwable t) {
            say(player, "canvas(): EXCEPTION " + t);
        }
        if (canvas == null) {
            say(player, "canvas: NULL");
            return;
        }
        say(player, "canvas layout=" + canvas.layoutCols() + "x" + canvas.layoutRows()
                + " tex=" + texOf(canvas) + " lastBucketMs=" + 0);
        GraphHistory h = canvas.history();
        say(player, "history=" + (h == null ? "null" : "size=" + h.size()));
        net.minecraft.client.renderer.texture.DynamicTexture tex = canvas.texture();
        say(player, "texture=" + tex + " glId=" + (tex == null ? -1 : tex.getGlTextureId()));
        // 决定性数据：canvas 内部像素到底有没有被画过。
        // 若像素非 0（有颜色）而屏幕仍黑 → 上传/绑定环节断；
        // 若像素全 0 → canvas 根本没画（render 早退 / drawOff 没执行）。
        try {
            java.lang.reflect.Field fp = RbmkScreenCanvas.class.getDeclaredField("pixels");
            java.lang.reflect.Field fd = RbmkScreenCanvas.class.getDeclaredField("pixelDirty");
            fp.setAccessible(true);
            fd.setAccessible(true);
            int[] px = (int[]) fp.get(canvas);
            say(player, "pixelDirty=" + fd.getBoolean(canvas)
                    + " pixelLen=" + (px == null ? -1 : px.length));
            if (px != null && px.length > 0) {
                say(player, "px[0]=" + Integer.toHexString(px[0])
                        + " px[mid]=" + Integer.toHexString(px[px.length / 2])
                        + " px[last]=" + Integer.toHexString(px[px.length - 1]));
            }
        } catch (Throwable t) {
            say(player, "pixel probe FAILED: " + t);
        }
        // 决定性测试：主动调一次 render，再读像素。
        // 若调后像素非 0 → TESR 从没调用过 render（渲染器/注册问题）；
        // 若调后仍全 0 → canvas 内部 image/g 不同步（canvas 自身问题）。
        try {
            java.lang.reflect.Field fg = RbmkScreenCanvas.class.getDeclaredField("g");
            fg.setAccessible(true);
            Object g = fg.get(canvas);
            say(player, "graphics=" + (g == null ? "NULL" : "ok"));
            java.lang.reflect.Field fi = RbmkScreenCanvas.class.getDeclaredField("image");
            fi.setAccessible(true);
            java.awt.image.BufferedImage img = (java.awt.image.BufferedImage) fi.get(canvas);
            say(player, "image=" + (img == null ? "NULL" : img.getWidth() + "x" + img.getHeight()
                    + " px00=" + Integer.toHexString(img.getRGB(0, 0))));
            canvas.render(System.currentTimeMillis(), true, te.getData(), te.getEvents(), 2, -1L);
            java.lang.reflect.Field fp2 = RbmkScreenCanvas.class.getDeclaredField("pixels");
            fp2.setAccessible(true);
            int[] px2 = (int[]) fp2.get(canvas);
            say(player, "AFTER manual render: px[0]=" + Integer.toHexString(px2[0])
                    + " px[mid]=" + Integer.toHexString(px2[px2.length / 2]));
        } catch (Throwable t) {
            say(player, "manual render FAILED: " + t);
        }
    }

    private static TileRbmkMonitorScreen findScreen(World w, BlockPos p) {
        TileEntity te = w.getTileEntity(p);
        if (te instanceof TileRbmkMonitorScreen) {
            return (TileRbmkMonitorScreen) te;
        }
        BlockPos ctrl = ScreenMultiblock.findController(w, p);
        if (ctrl != null && w.getTileEntity(ctrl) instanceof TileRbmkMonitorScreen) {
            return (TileRbmkMonitorScreen) w.getTileEntity(ctrl);
        }
        return null;
    }

    private static String texOf(RbmkScreenCanvas c) {
        try {
            java.lang.reflect.Field fw = RbmkScreenCanvas.class.getDeclaredField("texW");
            java.lang.reflect.Field fh = RbmkScreenCanvas.class.getDeclaredField("texH");
            fw.setAccessible(true);
            fh.setAccessible(true);
            return fw.getInt(c) + "x" + fh.getInt(c);
        } catch (Throwable t) {
            return "?";
        }
    }

    private static void say(EntityPlayer p, String s) {
        p.sendMessage(new TextComponentString("§b[RBMK-DBG] §f" + s));
    }
}
