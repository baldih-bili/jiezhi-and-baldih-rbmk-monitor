package com.jiezhirbmkmod.dfc;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.jiezhirbmkmod.RbmkMonitorMod;
import com.jiezhirbmkmod.Tags;
import com.jiezhirbmkmod.alarm.AlertRules;
import com.jiezhirbmkmod.block.TileAlarmLight;
import com.jiezhirbmkmod.block.TileRbmkMonitorScreen;
import com.jiezhirbmkmod.block.TileRbmkSiren;
import net.minecraft.block.Block;
import net.minecraft.block.BlockRedstoneWire;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * v18.8 告警联动矩阵：与 {@link WatchChain} 并行的第二条自动化链。
 *
 * <p>区别：watch 盯的是"某个数值越过阈值"，link 盯的是"屏幕判定的告警等级"。
 * 规则按绑定的 RBMK 控制台为键，形如 {@code link add 2 do alarm}，落盘
 * {@code rbmk_link.json}，重启不丢。等级 1=预警 / 2=危急 / 3=熔毁，命中条件为
 * "当前等级 ≥ 规则等级"，同一条规则 10 秒冷却。</p>
 *
 * <p>动作比 watch 多两样：{@code msg <文本>} 全员通知、{@code redstone x y z 0-15}
 * 远程红石输出；另有 {@code light}（附近报警灯点亮到该等级）。所有动作都写
 * 审计与时间线，专用服务端不碰任何客户端类。</p>
 */
@Mod.EventBusSubscriber(modid = Tags.MODID)
public final class AlarmLinkChain {

    public static final String ACTION_ALARM = "alarm";
    public static final String ACTION_SCRAM = "scram";
    public static final String ACTION_AUDIT = "audit";
    public static final String ACTION_MSG = "msg";
    public static final String ACTION_REDSTONE = "redstone";
    public static final String ACTION_LIGHT = "light";
    public static final String[] ACTIONS = {ACTION_ALARM, ACTION_SCRAM, ACTION_AUDIT,
            ACTION_MSG, ACTION_REDSTONE, ACTION_LIGHT};

    /** Gson 直接反序列化的规则结构 */
    public static final class Rule {
        public String key;
        public int level;
        public String action;
        public String arg;
        public String createdBy;
        public long createdAt;

        public String describe() {
            return "level " + level + " do " + action + (arg == null || arg.isEmpty() ? "" : " " + arg);
        }
    }

    private static final long SCAN_INTERVAL = 20L;
    private static final long COOLDOWN = 200L;
    private static final int MAX_RULES = 64;
    private static final Object LOCK = new Object();
    private static final List<Rule> RULES = new ArrayList<Rule>();
    private static final List<Long> LAST_FIRE = new ArrayList<Long>();
    private static File storeFile;
    private static boolean loaded;
    private static long ticks;

    private AlarmLinkChain() {
    }

    private static File store() {
        if (storeFile != null) {
            return storeFile;
        }
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null) {
            return null;
        }
        storeFile = new File(server.getDataDirectory(), "rbmk_link.json");
        return storeFile;
    }

    private static void loadIfNeeded() {
        if (loaded) {
            return;
        }
        loaded = true;
        File f = store();
        if (f == null || !f.exists()) {
            return;
        }
        try (FileReader r = new FileReader(f)) {
            Type t = new TypeToken<List<Rule>>() { }.getType();
            List<Rule> from = new Gson().fromJson(r, t);
            if (from != null) {
                RULES.clear();
                LAST_FIRE.clear();
                for (Rule rule : from) {
                    if (rule != null && rule.key != null && rule.level >= 1 && rule.level <= 3
                            && isAction(rule.action)) {
                        RULES.add(rule);
                        LAST_FIRE.add(0L);
                    }
                }
            }
        } catch (Throwable t) {
            RbmkMonitorMod.warn("alarm link load failed: {}", t.toString());
        }
    }

    private static void save() {
        File f = store();
        if (f == null) {
            return;
        }
        try (java.io.Writer w = new java.io.OutputStreamWriter(
                new java.io.FileOutputStream(f), StandardCharsets.UTF_8)) {
            new Gson().toJson(RULES, w);
        } catch (Throwable t) {
            RbmkMonitorMod.warn("alarm link save failed: {}", t.toString());
        }
    }

    public static boolean isAction(String action) {
        if (action == null) {
            return false;
        }
        for (String s : ACTIONS) {
            if (s.equalsIgnoreCase(action)) {
                return true;
            }
        }
        return false;
    }

    /** 新增规则；返回错误信息（null = 成功） */
    public static String addRule(World world, BlockPos consolePos, int level, String action,
            String arg, String player) {
        if (level < 1 || level > 3) {
            return "level must be 1 (warn) / 2 (high) / 3 (critical)";
        }
        if (!isAction(action)) {
            return "unknown action '" + action + "' (alarm/scram/audit/msg/redstone/light)";
        }
        String checkedArg = arg == null ? "" : arg.trim();
        if (checkedArg.length() > 120) {
            checkedArg = checkedArg.substring(0, 120);
        }
        if (ACTION_REDSTONE.equalsIgnoreCase(action) && !validRedstoneArg(checkedArg)) {
            return "usage: link add <level> do redstone <x> <y> <z> <0-15>";
        }
        synchronized (LOCK) {
            loadIfNeeded();
            if (RULES.size() >= MAX_RULES) {
                return "rule table full (" + MAX_RULES + ")";
            }
            Rule rule = new Rule();
            rule.key = world.provider.getDimension() + ":" + consolePos.getX() + ":"
                    + consolePos.getY() + ":" + consolePos.getZ();
            rule.level = level;
            rule.action = action.toLowerCase(java.util.Locale.ROOT);
            rule.arg = checkedArg;
            rule.createdBy = player == null ? "terminal" : player;
            rule.createdAt = System.currentTimeMillis();
            RULES.add(rule);
            LAST_FIRE.add(0L);
            save();
        }
        AuditLog.log(player, "LINK_ADD", ruleText(level, action, checkedArg) + " @" + consolePos);
        return null;
    }

    private static String ruleText(int level, String action, String arg) {
        return "level " + level + " do " + action + (arg == null || arg.isEmpty() ? "" : " " + arg);
    }

    private static boolean validRedstoneArg(String arg) {
        String[] seg = arg.trim().split("\\s+");
        if (seg.length != 4) {
            return false;
        }
        try {
            int x = Integer.parseInt(seg[0]);
            int y = Integer.parseInt(seg[1]);
            int z = Integer.parseInt(seg[2]);
            int s = Integer.parseInt(seg[3]);
            return Math.abs(x) <= 30000000 && y >= 0 && y <= 255 && Math.abs(z) <= 30000000
                    && s >= 0 && s <= 15;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public static String removeRule(int idx) {
        synchronized (LOCK) {
            loadIfNeeded();
            if (idx < 1 || idx > RULES.size()) {
                return null;
            }
            Rule r = RULES.remove(idx - 1);
            LAST_FIRE.remove(idx - 1);
            save();
            AuditLog.log(null, "LINK_DEL", r.describe());
            return r.describe();
        }
    }

    public static int clearRules() {
        synchronized (LOCK) {
            loadIfNeeded();
            int n = RULES.size();
            RULES.clear();
            LAST_FIRE.clear();
            if (n > 0) {
                save();
                AuditLog.log(null, "LINK_CLEAR", n + " rules");
            }
            return n;
        }
    }

    public static List<Rule> snapshotRules() {
        synchronized (LOCK) {
            loadIfNeeded();
            return new ArrayList<Rule>(RULES);
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !RbmkConfig.allowAlarmLink) {
            return;
        }
        if (++ticks % SCAN_INTERVAL != 0L) {
            return;
        }
        List<Rule> rules = snapshotRules();
        if (rules.isEmpty()) {
            return;
        }
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null) {
            return;
        }
        for (int i = 0; i < rules.size(); ++i) {
            Rule rule = rules.get(i);
            World world = worldFor(rule.key);
            TileEntity console = consoleFor(world, rule.key);
            if (console == null || !RbmkBridge.isConsole(console)) {
                continue;
            }
            RbmkSnapshot s = RbmkSnapshot.empty();
            if (!RbmkBridge.read(console, s) || !s.linked || s.offline || s.cold) {
                continue;
            }
            int level = AlertRules.evaluate(s, RbmkConfig.defaultWarnC, RbmkConfig.defaultCritC,
                    RbmkConfig.defaultRateWarnD, RbmkConfig.defaultFluxWarnF).level;
            if (level < rule.level) {
                continue;
            }
            synchronized (LOCK) {
                if (i < LAST_FIRE.size() && ticks - LAST_FIRE.get(i) < COOLDOWN) {
                    continue;
                }
                if (i < LAST_FIRE.size()) {
                    LAST_FIRE.set(i, ticks);
                }
            }
            fire(world, console, rule, level);
        }
    }

    private static World worldFor(String key) {
        try {
            int dim = Integer.parseInt(key.substring(0, key.indexOf(':')));
            return DimensionManager.getWorld(dim);
        } catch (Throwable t) {
            return null;
        }
    }

    private static TileEntity consoleFor(World world, String key) {
        if (world == null) {
            return null;
        }
        String[] seg = key.split(":");
        if (seg.length != 4) {
            return null;
        }
        try {
            return world.getTileEntity(new BlockPos(Integer.parseInt(seg[1]),
                    Integer.parseInt(seg[2]), Integer.parseInt(seg[3])));
        } catch (Throwable t) {
            return null;
        }
    }

    private static void fire(World world, TileEntity console, Rule rule, int level) {
        String where = "dim" + world.provider.getDimension() + " @" + console.getPos();
        String detail = rule.describe() + " (alert " + level + ") " + where;
        try {
            if (ACTION_ALARM.equals(rule.action)) {
                for (TileRbmkSiren siren : sirensNear(world, console.getPos())) {
                    siren.testBlare();
                }
                announce(world, TextFormatting.YELLOW, "[联动] 告警等级 " + level + "：" + detail);
            } else if (ACTION_SCRAM.equals(rule.action)) {
                BlockPos center = RbmkControl.reactorCenter(world, console);
                int set = 0;
                for (TileEntity rod : RbmkControl.collectRods(world, center, 7)) {
                    if (RbmkControl.setRodLevel(rod, 0.0D)) {
                        ++set;
                    }
                }
                announce(world, TextFormatting.RED, "[联动] 告警等级 " + level
                        + " 自动 SCRAM，插棒 " + set + " 根。" + where);
            } else if (ACTION_MSG.equals(rule.action)) {
                String text = rule.arg == null || rule.arg.isEmpty() ? "RBMK alert level " + level : rule.arg;
                announce(world, TextFormatting.RED, "[联动] " + text + " (" + where + ")");
            } else if (ACTION_REDSTONE.equals(rule.action)) {
                emitRedstone(world, console.getPos(), rule.arg);
            } else if (ACTION_LIGHT.equals(rule.action)) {
                int n = 0;
                for (TileAlarmLight lamp : lampsNear(world, console.getPos())) {
                    lamp.setColor(AlertRules.colorFor(level));
                    lamp.setManualEnabled(true);
                    lamp.setPowered(true);
                    lamp.setRpm(AlertRules.rpmFor(level));
                    ++n;
                }
                announce(world, TextFormatting.YELLOW, "[联动] 已点亮 " + n + " 盏报警灯至等级 " + level + "。" + where);
            } else {
                AuditLog.log(null, "LINK_HIT", detail);
            }
        } catch (Throwable t) {
            RbmkMonitorMod.warn("alarm link fire failed: {}", t.toString());
        }
        AuditLog.log(null, "LINK_HIT", detail);
        DutyTimeline.record("LINK", "SYSTEM", rule.action + " " + detail, world, console.getPos());
    }

    /** 远程红石：目标格必须是空气/红线/红石块，避免破坏玩家建筑。 */
    private static void emitRedstone(World world, BlockPos consolePos, String arg) {
        String[] seg = arg.trim().split("\\s+");
        if (seg.length != 4) {
            return;
        }
        int x = Integer.parseInt(seg[0]);
        int y = Integer.parseInt(seg[1]);
        int z = Integer.parseInt(seg[2]);
        int strength = Integer.parseInt(seg[3]);
        BlockPos target = new BlockPos(x, y, z);
        if (Math.abs(x - consolePos.getX()) > 256 || Math.abs(z - consolePos.getZ()) > 256
                || Math.abs(y - consolePos.getY()) > 64) {
            RbmkMonitorMod.warn("alarm link redstone target too far, skipped");
            return;
        }
        IBlockState state = world.getBlockState(target);
        Block block = state.getBlock();
        TileRbmkMonitorScreen screen = TileRbmkMonitorScreen.findScreenNear(world, consolePos, 32, null);
        boolean ours = screen != null && screen.isRemoteRedstoneAt(x, y, z);
        boolean replaceable = block.isAir(state, world, target) || ours;
        if (!replaceable) {
            return;
        }
        IBlockState output = strength >= 15 ? Blocks.REDSTONE_BLOCK.getDefaultState()
                : Blocks.REDSTONE_WIRE.getDefaultState().withProperty(BlockRedstoneWire.POWER,
                        Integer.valueOf(strength));
        world.setBlockState(target, output, 2);
        world.notifyNeighborsOfStateChange(target, output.getBlock(), false);
        if (screen != null) {
            screen.setRemoteRedstone(x, y, z, strength);
        }
    }

    private static List<TileRbmkSiren> sirensNear(World world, BlockPos center) {
        List<TileRbmkSiren> out = new ArrayList<TileRbmkSiren>();
        for (TileEntity te : tilesNear(world, center, 24)) {
            if (te instanceof TileRbmkSiren) {
                out.add((TileRbmkSiren) te);
            }
        }
        return out;
    }

    private static List<TileAlarmLight> lampsNear(World world, BlockPos center) {
        List<TileAlarmLight> out = new ArrayList<TileAlarmLight>();
        for (TileEntity te : tilesNear(world, center, 32)) {
            if (te instanceof TileAlarmLight) {
                out.add((TileAlarmLight) te);
            }
        }
        return out;
    }

    private static List<TileEntity> tilesNear(World world, BlockPos center, int radius) {
        List<TileEntity> out = new ArrayList<TileEntity>();
        if (world == null || center == null) {
            return out;
        }
        for (int cx = (center.getX() - radius) >> 4; cx <= (center.getX() + radius) >> 4; ++cx) {
            for (int cz = (center.getZ() - radius) >> 4; cz <= (center.getZ() + radius) >> 4; ++cz) {
                Chunk chunk;
                try {
                    chunk = world.getChunkProvider().getLoadedChunk(cx, cz);
                } catch (Throwable ignored) {
                    continue;
                }
                if (chunk == null) {
                    continue;
                }
                for (TileEntity te : chunk.getTileEntityMap().values()) {
                    if (te.getPos().distanceSq(center) <= (double) radius * (double) radius) {
                        out.add(te);
                    }
                }
            }
        }
        return out;
    }

    private static void announce(World world, TextFormatting color, String text) {
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null) {
            return;
        }
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            p.sendStatusMessage(new TextComponentString(color + "[jiezhirbmkmod] " + text), false);
        }
    }
}
