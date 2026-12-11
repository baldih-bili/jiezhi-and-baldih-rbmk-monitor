package com.jiezhirbmkmod.dfc;

import java.time.LocalDate;
import java.util.WeakHashMap;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * 4/1 愚人节彩蛋（v18.8.8）。
 *
 * <p>只在系统日期为 4 月 1 日当天生效：
 * <ul>
 *   <li>本模组物品/方块从创造栏隐藏——玩家在创造模式两个 tab 里看不到任何本模组东西；</li>
 *   <li>但原版 {@code /give} 照常能拿到并正常使用；</li>
 *   <li>任意玩家通过指令获得本模组物品时，聊天框输出一句彩蛋台词。</li>
 * </ul>
 * 非 4/1 时：全部逻辑静默跳过、零行为变化——不输出台词、不改创造栏、不起后台任务。
 *
 * <p>注意：这台机器的 JEI 不是本模组依赖、且未安装，所以"JEI 隐藏"实际无需处理；
 * 创造栏隐藏 + give 检测是玩家实际可见的全部效果。</p>
 */
public final class AprilFoolsEasterEgg {

    /** 彩蛋台词（含 modid 前缀，按用户指定原文，注意原文是 jeizhirbmkmod，非 Tags.MODID） */
    public static final String EGG_LINE =
            "[jeizhirbmkmod]显示屏功能撤销了，中国式家长太神奇了";

    public AprilFoolsEasterEgg() {
    }

    /**
     * 唯一的日期闸门。所有彩蛋行为必须先调它。
     * 用系统本地日期（LocalDate.now()），非 4/1 恒 false。
     */
    public static boolean isActive() {
        LocalDate d = LocalDate.now();
        return d.getMonthValue() == 4 && d.getDayOfMonth() == 1;
    }

    /**
     * 创造栏过滤：4/1 时把传入的列表清空（本模组 tab 只含本模组物品），
     * 非 4/1 什么都不做。
     */
    @SideOnly(Side.CLIENT)
    public static void filterCreativeList(net.minecraft.util.NonNullList<ItemStack> list) {
        if (!isActive()) {
            return;
        }
        list.clear();
    }

    // ---- give 检测 ----
    // 没有 CommandEvent（1.12.2 无此类），用服务端 tick 扫描玩家背包里
    // 本模组物品的总数，发现增量则视为"通过指令获得"，发一次台词。

    /** 每个玩家上次统计的本模组物品总数 */
    private static final WeakHashMap<EntityPlayer, Integer> LAST_COUNT =
            new WeakHashMap<EntityPlayer, Integer>();

    /** 已提示过的玩家（WeakHashMap 随玩家 GC 自动清理） */
    private static final WeakHashMap<EntityPlayer, Boolean> NOTIFIED =
            new WeakHashMap<EntityPlayer, Boolean>();

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        // 非 4/1：零副作用直接返回，连玩家集合都不遍历
        if (!isActive()) {
            return;
        }
        net.minecraft.server.MinecraftServer server =
                net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null) {
            return;
        }
        for (EntityPlayer player : server.getPlayerList().getPlayers()) {
            if (player == null || player.world == null || player.world.isRemote) {
                continue;
            }
            int now = countModItems(player);
            Integer prev = LAST_COUNT.get(player);
            LAST_COUNT.put(player, Integer.valueOf(now));
            if (prev != null && now > prev.intValue() && !NOTIFIED.containsKey(player)) {
                player.sendMessage(new TextComponentString(EGG_LINE));
                NOTIFIED.put(player, Boolean.TRUE);
            }
        }
    }

    /** 统计玩家背包里本模组的 Item 数量（按 registry 名前缀判定）。 */
    private static int countModItems(EntityPlayer player) {
        int total = 0;
        for (int i = 0; i < player.inventory.getSizeInventory(); ++i) {
            ItemStack s = player.inventory.getStackInSlot(i);
            if (s == null || s.isEmpty()) {
                continue;
            }
            Item item = s.getItem();
            net.minecraft.util.ResourceLocation key = item.getRegistryName();
            // 用字符串前缀判定（避开不同 Forge 映射里 getResourceDomain/getNamespace 的差异）
            if (key != null && key.toString().startsWith("jiezhirbmkmod:")) {
                total += s.getCount();
            }
        }
        return total;
    }

    /** 测试/调试用：清空缓存状态 */
    public static void resetStateForTest() {
        LAST_COUNT.clear();
        NOTIFIED.clear();
    }

    /** 测试/调试用：某玩家是否已提示 */
    public static boolean isNotified(EntityPlayer p) {
        return NOTIFIED.containsKey(p);
    }

    /** 测试/调试用：本模块物品计数（便于哨兵测试验证） */
    public static int debugCount(EntityPlayer p) {
        return countModItems(p);
    }
}
