package com.jiezhirbmkmod.item;

import java.util.List;
import java.util.Locale;

import javax.annotation.Nullable;

import com.jiezhirbmkmod.dfc.RbmkBridge;
import com.jiezhirbmkmod.dfc.RbmkConfig;
import com.jiezhirbmkmod.dfc.RbmkSnapshot;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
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
 * v18.8 数据卡带：把一瞬间堆况"拔"下来带走。
 *
 * <p>右键 RBMK 控制台绑定；潜行 + 右键任意处把绑定控制台的快照写进物品 NBT；
 * 空手右键（不潜行）离线读取卡带内容。终端 {@code cartridge} 命令同样读手持卡带。
 * 写卡只在服务端发生，读取完全来自 NBT —— 换维度、下线的堆况照样能看。</p>
 */
public class ItemDataCartridge extends Item {

    private static final String NBT_DIM = "RbmkDim";
    private static final String NBT_X = "RbmkX";
    private static final String NBT_Y = "RbmkY";
    private static final String NBT_Z = "RbmkZ";
    private static final String NBT_STAMP = "RbmkStamp";
    private static final String NBT_AVG = "RbmkAvgHeat";
    private static final String NBT_MAX = "RbmkMaxHeat";
    private static final String NBT_FLUX = "RbmkFlux";
    private static final String NBT_STEAM = "RbmkSteam";
    private static final String NBT_WATER = "RbmkWater";
    private static final String NBT_RISK = "RbmkRisk";
    private static final String NBT_MELT = "RbmkMeltdown";
    private static final String NBT_READY = "RbmkReady";

    public ItemDataCartridge() {
        this.setRegistryName("jiezhirbmkmod", "rbmk_data_cartridge");
        this.setTranslationKey("rbmk_data_cartridge");
        this.setMaxStackSize(1);
        this.setCreativeTab(ModItems.TAB);
    }

    /** 手持卡带（主手优先），没有则返回空栈。 */
    public static ItemStack findHeld(EntityPlayer player) {
        if (player == null) {
            return ItemStack.EMPTY;
        }
        ItemStack main = player.getHeldItemMainhand();
        if (!main.isEmpty() && main.getItem() instanceof ItemDataCartridge) {
            return main;
        }
        ItemStack off = player.getHeldItemOffhand();
        if (!off.isEmpty() && off.getItem() instanceof ItemDataCartridge) {
            return off;
        }
        IInventory inv = player.inventory;
        for (int i = 0; i < inv.getSizeInventory(); ++i) {
            ItemStack s = inv.getStackInSlot(i);
            if (!s.isEmpty() && s.getItem() instanceof ItemDataCartridge) {
                return s;
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public EnumActionResult onItemUse(EntityPlayer player, World world, BlockPos pos, EnumHand hand,
            EnumFacing facing, float hitX, float hitY, float hitZ) {
        TileEntity te = RbmkBridge.resolveDataSource(world, pos);
        if (!RbmkBridge.isConsole(te)) {
            return EnumActionResult.PASS;
        }
        if (world.isRemote) {
            return EnumActionResult.SUCCESS;
        }
        ItemStack stack = player.getHeldItem(hand);
        if (stack.isEmpty()) {
            return EnumActionResult.PASS;
        }
        NBTTagCompound nbt = nbt(stack);
        nbt.setInteger(NBT_DIM, world.provider.getDimension());
        nbt.setInteger(NBT_X, pos.getX());
        nbt.setInteger(NBT_Y, pos.getY());
        nbt.setInteger(NBT_Z, pos.getZ());
        nbt.setBoolean(NBT_READY, false);
        say(player, TextFormatting.GREEN, "[卡带] 已绑定 RBMK 控制台 @ "
                + pos.getX() + "," + pos.getY() + "," + pos.getZ()
                + "（潜行 + 右键写入快照）");
        return EnumActionResult.SUCCESS;
    }

    @Override
    public net.minecraft.util.ActionResult<ItemStack> onItemRightClick(World world, EntityPlayer player,
            EnumHand hand) {
        ItemStack stack = player.getHeldItem(hand);
        if (stack.isEmpty()) {
            return super.onItemRightClick(world, player, hand);
        }
        if (!world.isRemote) {
            if (player.isSneaking()) {
                this.write(world, player, stack);
            } else {
                this.read(player, stack);
            }
        }
        return new net.minecraft.util.ActionResult<ItemStack>(EnumActionResult.SUCCESS, stack);
    }

    private void write(World world, EntityPlayer player, ItemStack stack) {
        NBTTagCompound nbt = nbt(stack);
        BlockPos bound = new BlockPos(nbt.getInteger(NBT_X), nbt.getInteger(NBT_Y), nbt.getInteger(NBT_Z));
        if (!nbt.hasKey(NBT_DIM)) {
            say(player, TextFormatting.YELLOW, "[卡带] 还没绑定控制台：先右键一台 RBMK 控制台。");
            return;
        }
        if (nbt.getInteger(NBT_DIM) != world.provider.getDimension()) {
            say(player, TextFormatting.YELLOW, "[卡带] 绑定的控制台在另一个维度，无法写入。");
            return;
        }
        TileEntity te = world.getTileEntity(bound);
        if (!RbmkBridge.isConsole(te)) {
            say(player, TextFormatting.RED, "[卡带] 绑定的控制台已不存在，请重新绑定。");
            return;
        }
        RbmkSnapshot s = RbmkSnapshot.empty();
        if (!RbmkBridge.read(te, s) || !s.linked) {
            say(player, TextFormatting.RED, "[卡带] 控制台读数失败，卡带保持原样。");
            return;
        }
        nbt.setLong(NBT_STAMP, System.currentTimeMillis());
        nbt.setDouble(NBT_AVG, s.avgHeat);
        nbt.setDouble(NBT_MAX, s.maxHeat);
        nbt.setInteger(NBT_FLUX, s.flux);
        nbt.setDouble(NBT_STEAM, s.steamTotal);
        nbt.setDouble(NBT_WATER, s.waterTotal);
        nbt.setDouble(NBT_RISK, s.meltRisk);
        nbt.setBoolean(NBT_MELT, s.meltdown);
        nbt.setBoolean(NBT_READY, true);
        com.jiezhirbmkmod.dfc.DutyTimeline.record("CARTRIDGE", player.getName(),
                "written @" + bound + " dim" + world.provider.getDimension(), world, bound);
        say(player, TextFormatting.GREEN, "[卡带] 已写入 " + s.columnCount + " 根柱的快照，"
                + "可离线读取或在终端 cartridge 回放。");
    }

    /** 1.12.2 的 ItemStack 没有 getOrCreateTagCompound，自己兜住空 NBT。 */
    private static NBTTagCompound nbt(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            tag = new NBTTagCompound();
            stack.setTagCompound(tag);
        }
        return tag;
    }

    /** 终端命令用：返回卡带摘要行，未写入时给出提示。 */
    public static String[] lines(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof ItemDataCartridge)) {
            return new String[]{"  No data cartridge in hand."};
        }
        NBTTagCompound nbt = stack.getTagCompound();
        if (nbt == null || !nbt.getBoolean(NBT_READY)) {
            return new String[]{"  Cartridge is blank. Right-click an RBMK console to bind,"
                    + " then sneak + right-click to write."};
        }
        String stamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
                .format(new java.util.Date(nbt.getLong(NBT_STAMP)));
        return new String[]{
                "  Cartridge snapshot  : " + stamp,
                "  Source console      : dim" + nbt.getInteger(NBT_DIM) + " @ "
                        + nbt.getInteger(NBT_X) + "," + nbt.getInteger(NBT_Y) + "," + nbt.getInteger(NBT_Z),
                "  Avg / peak column   : " + fmt(nbt.getDouble(NBT_AVG)) + " / " + fmt(nbt.getDouble(NBT_MAX)) + " C",
                "  Flux / steam / water: " + nbt.getInteger(NBT_FLUX) + " / "
                        + fmt(nbt.getDouble(NBT_STEAM)) + " / " + fmt(nbt.getDouble(NBT_WATER)),
                "  Melt risk           : " + Math.round(nbt.getDouble(NBT_RISK) * 100.0D) + "%"
                        + (nbt.getBoolean(NBT_MELT) ? "  [MELTDOWN]" : "")
        };
    }

    private void read(EntityPlayer player, ItemStack stack) {
        String[] lines = lines(stack);
        for (int i = 0; i < lines.length; ++i) {
            say(player, TextFormatting.AQUA, lines[i]);
        }
    }

    private static void say(EntityPlayer player, TextFormatting color, String text) {
        if (player == null) {
            return;
        }
        player.sendStatusMessage((ITextComponent) new TextComponentString(color + text), false);
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.1f", Double.valueOf(v));
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, @Nullable World world, List<String> tooltip, ITooltipFlag flag) {
        tooltip.add(TextFormatting.GRAY + I18n.format("tooltip.jiezhirbmkmod.rbmk_data_cartridge.0"));
        NBTTagCompound nbt = stack.getTagCompound();
        if (nbt != null && nbt.getBoolean(NBT_READY)) {
            tooltip.add(TextFormatting.AQUA + I18n.format("tooltip.jiezhirbmkmod.rbmk_data_cartridge.1",
                    Integer.valueOf(nbt.getInteger(NBT_X)), Integer.valueOf(nbt.getInteger(NBT_Y)),
                    Integer.valueOf(nbt.getInteger(NBT_Z))));
        } else if (nbt != null && nbt.hasKey(NBT_DIM)) {
            tooltip.add(TextFormatting.DARK_GRAY + I18n.format("tooltip.jiezhirbmkmod.rbmk_data_cartridge.2"));
        }
    }
}
