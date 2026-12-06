package com.jiezhirbmkmod.item;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import com.jiezhirbmkmod.block.BlockRbmkScreen;
import com.jiezhirbmkmod.block.BlockRbmkScreenPart;
import com.jiezhirbmkmod.block.ModBlocks;
import com.jiezhirbmkmod.block.ScreenMultiblock;
import com.jiezhirbmkmod.dfc.ScreenMatrix;
import com.jiezhirbmkmod.dfc.ScreenMergeRegistry;
import com.jiezhirbmkmod.dfc.ScreenStructure;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * v18.8 结构扫描仪：对准 4×3 屏的任意零件或控制器，聊天栏给出结构诊断。
 *
 * <p>逐格核对 12 块屏零件的存在与朝向，并读取 {@link ScreenMergeRegistry}
 * 报告当前拼接矩阵（模块数、主控、成员、朝向/倾角）。只读取世界状态，
 * 不修改任何方块 —— 校验失败也只报告，不自动修复。</p>
 */
public class ItemStructureScanner extends Item {

    public ItemStructureScanner() {
        this.setRegistryName("jiezhirbmkmod", "rbmk_structure_scanner");
        this.setTranslationKey("rbmk_structure_scanner");
        this.setMaxStackSize(1);
        this.setCreativeTab(ModItems.TAB);
    }

    @Override
    public EnumActionResult onItemUse(EntityPlayer player, World world, BlockPos pos, EnumHand hand,
            EnumFacing facing, float hitX, float hitY, float hitZ) {
        if (world.isRemote) {
            return EnumActionResult.SUCCESS;
        }
        IBlockState clicked = world.getBlockState(pos);
        BlockPos controller = pos;
        if (!(clicked.getBlock() instanceof BlockRbmkScreen)) {
            controller = ScreenMultiblock.findController(world, pos);
            if (controller == null) {
                say(player, TextFormatting.YELLOW, "[扫描仪] 对准的不是 RBMK 4×3 屏或其零件。");
                return EnumActionResult.SUCCESS;
            }
            clicked = world.getBlockState(controller);
        }
        if (!(clicked.getBlock() instanceof BlockRbmkScreen)) {
            say(player, TextFormatting.YELLOW, "[扫描仪] 找不到屏控制器。");
            return EnumActionResult.SUCCESS;
        }
        EnumFacing screenFacing = clicked.getValue(BlockRbmkScreen.FACING);
        Diagnostic d = diagnose(world, controller, screenFacing);
        say(player, TextFormatting.AQUA, "[扫描仪] 控制器 @ "
                + controller.getX() + "," + controller.getY() + "," + controller.getZ()
                + "  朝向 " + screenFacing.getName());

        ScreenMergeRegistry reg = ScreenMergeRegistry.get(world);
        ScreenMatrix matrix = reg == null ? null : reg.matrixAt(controller);
        if (matrix == null || !matrix.isValid()) {
            say(player, TextFormatting.GRAY, "[扫描仪] 未加入拼接矩阵（独立 4×3 屏）。");
        } else {
            say(player, TextFormatting.GREEN, "[扫描仪] 矩阵 #" + matrix.id + "  "
                    + matrix.cols + "x" + matrix.rows + " 模块（" + matrix.blocksWide()
                    + "x" + matrix.blocksHigh() + " 方块）  成员 " + matrix.members.size()
                    + "  主控 " + matrix.master.getX() + "," + matrix.master.getY() + ","
                    + matrix.master.getZ() + "  倾角档 " + matrix.tilt);
            if (matrix.facing != screenFacing) {
                say(player, TextFormatting.RED, "[扫描仪] ⚠ 矩阵朝向 " + matrix.facing.getName()
                        + " 与所扫屏不一致，可能来自旧版存档。");
            }
        }

        if (d.bad == 0) {
            say(player, TextFormatting.GREEN, "[扫描仪] 12/12 零件齐全且朝向一致，结构正常。");
        } else {
            say(player, TextFormatting.RED, "[扫描仪] 发现 " + d.bad + "/12 个异常零件：");
            for (int i = 0; i < d.details.size(); ++i) {
                say(player, TextFormatting.YELLOW, "  " + d.details.get(i));
            }
        }
        return EnumActionResult.SUCCESS;
    }

    private static Diagnostic diagnose(World world, BlockPos origin, EnumFacing facing) {
        Diagnostic out = new Diagnostic();
        for (int part = 0; part < ScreenStructure.PARTS; ++part) {
            BlockPos p = ScreenStructure.partPos(origin, part, facing);
            if (p == null) {
                out.bad++;
                out.details.add("part " + part + " 坐标计算失败");
                continue;
            }
            IBlockState state = world.getBlockState(p);
            if (!(state.getBlock() instanceof BlockRbmkScreenPart)) {
                out.bad++;
                if (out.details.size() < 8) {
                    out.details.add("part " + part + " @ " + p.getX() + "," + p.getY() + ","
                            + p.getZ() + " 缺失或不是屏零件");
                }
                continue;
            }
            EnumFacing actual = state.getValue(BlockRbmkScreenPart.FACING);
            if (actual != facing) {
                out.bad++;
                if (out.details.size() < 8) {
                    out.details.add("part " + part + " @ " + p.getX() + "," + p.getY() + ","
                            + p.getZ() + " 朝向 " + actual.getName() + "（应为 " + facing.getName() + "）");
                }
            }
        }
        return out;
    }

    private static final class Diagnostic {
        int bad;
        final List<String> details = new ArrayList<String>();
    }

    private static void say(EntityPlayer player, TextFormatting color, String text) {
        if (player == null) {
            return;
        }
        player.sendStatusMessage((ITextComponent) new TextComponentString(color + text), false);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, @Nullable World world, List<String> tooltip, ITooltipFlag flag) {
        tooltip.add(TextFormatting.GRAY + I18n.format("tooltip.jiezhirbmkmod.rbmk_structure_scanner.0"));
        tooltip.add(TextFormatting.DARK_GRAY + I18n.format("tooltip.jiezhirbmkmod.rbmk_structure_scanner.1"));
    }
}
