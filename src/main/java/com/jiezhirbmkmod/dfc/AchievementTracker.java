package com.jiezhirbmkmod.dfc;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementManager;
import net.minecraft.advancements.PlayerAdvancements;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * RBMK 值班日志成就系统（1.12.2 advancement，单开一页）+ 通用计数器引擎。
 *
 * <p>成就 JSON 在 {@code data/jiezhirbmkmod/advancements/}，全部用
 * {@code minecraft:impossible} trigger（criterion 名 {@link #CRITERION}），永不自然触发，
 * 完全由本类在服务端手动 {@code grantCriterion}。</p>
 *
 * <h3>计数器引擎（1000+ 成就的可扩展判定）</h3>
 * <p>每个成就绑定一个统计键（counter key）与阈值。映射从类路径资源
 * {@code /data/jiezhirbmkmod/achievement_map.txt} 读取（每行 {@code id|counter|threshold}），
 * 避免把上千条映射硬编码进 Java。事件点调用 {@link #onEvent(String, int)} 递增计数，
 * 引擎检查该键下所有已达阈值且未授予的成就。</p>
 * <p>计数持久化在存档目录 {@code rbmk_counters.dat}（Properties），崩服不丢。</p>
 *
 * <h3>授予语义</h3>
 * <p>玩家级成就授予当前玩家；机组级成就（GLOBAL set）写入全局里程碑文件
 * {@code rbmk_milestones.dat} 并授予所有在线玩家，之后加入的玩家登录时补授。</p>
 */
public final class AchievementTracker {

    /** 事件监听注册需要实例（@SubscribeEvent 方法在此类上）。 */
    public AchievementTracker() {}

    private static final String MOD = "jiezhirbmkmod";
    private static final String CRITERION = "trigger";
    private static final String MAP_RESOURCE = "/data/jiezhirbmkmod/achievement_map.txt";

    /** 机组级成就 id（全服共享） */
    private static final Set<String> GLOBAL = new HashSet<String>();
    static {
        GLOBAL.add("safe_shutdown");
        GLOBAL.add("clean_shift");
        GLOBAL.add("chain_of_command");
    }

    // ---- 计数器引擎 ----
    private static final Object LOCK = new Object();
    /** achievement id -> counter key */
    private static final Map<String, String> ACH_COUNTER = new HashMap<String, String>();
    /** achievement id -> threshold */
    private static final Map<String, Long> ACH_THRESHOLD = new HashMap<String, Long>();
    /** counter key -> 该键下所有成就 id（升序阈值） */
    private static final Map<String, List<String>> BY_COUNTER = new HashMap<String, List<String>>();
    /** counter key -> 当前值 */
    private static final Map<String, Long> COUNTERS = new HashMap<String, Long>();
    private static boolean mapLoaded = false;

    private static boolean countersLoaded = false;
    /** 计数器脏标记：onEvent 只标记，由 server tick 定期落盘，避免高频 IO */
    private static boolean countersDirty = false;
    private static boolean milestonesLoaded = false;
    /** 已达成的机组级里程碑 */
    private static final Set<String> DONE = new HashSet<String>();

    /** "零事故班次"连续计时起点（毫秒）；遇到 ALERT/SCRAM 归零重计 */
    private static volatile long cleanSince = System.currentTimeMillis();
    private static long lastTickCheckMs;
    private static final long CLEAN_SHIFT_MS = 24L * 60L * 60L * 1000L;

    private static void resetCleanSince() {
        cleanSince = System.currentTimeMillis();
    }

    // ---------------------------------------------------------------- 映射加载

    /** 读取 achievement_map.txt，建立 id -> (counter,threshold) 索引。 */
    private static void ensureMap() {
        synchronized (LOCK) {
            if (mapLoaded) {
                return;
            }
            mapLoaded = true;
            try {
                InputStream in = AchievementTracker.class.getResourceAsStream(MAP_RESOURCE);
                if (in == null) {
                    com.jiezhirbmkmod.RbmkMonitorMod.warn(
                            "[rbmkachv] 缺少映射资源 " + MAP_RESOURCE + "，成就引擎停用");
                    return;
                }
                BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                try {
                    String line;
                    List<String> keys = new ArrayList<String>();
                    while ((line = r.readLine()) != null) {
                        line = line.trim();
                        if (line.isEmpty() || line.startsWith("#")) {
                            continue;
                        }
                        String[] p = line.split("\\|");
                        if (p.length != 3) {
                            continue;
                        }
                        String id = p[0].trim();
                        String key = p[1].trim();
                        long th;
                        try {
                            th = Long.parseLong(p[2].trim());
                        } catch (NumberFormatException bad) {
                            continue;
                        }
                        ACH_COUNTER.put(id, key);
                        ACH_THRESHOLD.put(id, th);
                        keys.add(id);
                    }
                    // 按阈值升序建立每个 counter 的成就列表
                    java.util.Collections.sort(keys, new java.util.Comparator<String>() {
                        @Override
                        public int compare(String a, String b) {
                            long ta = ACH_THRESHOLD.containsKey(a) ? ACH_THRESHOLD.get(a) : 0L;
                            long tb = ACH_THRESHOLD.containsKey(b) ? ACH_THRESHOLD.get(b) : 0L;
                            return ta < tb ? -1 : (ta > tb ? 1 : 0);
                        }
                    });
                    for (String id : keys) {
                        String key = ACH_COUNTER.get(id);
                        List<String> list = BY_COUNTER.get(key);
                        if (list == null) {
                            list = new ArrayList<String>();
                            BY_COUNTER.put(key, list);
                        }
                        list.add(id);
                    }
                } finally {
                    r.close();
                }
            } catch (Throwable t) {
                com.jiezhirbmkmod.RbmkMonitorMod.warn(
                        "[rbmkachv] 映射加载失败: " + t);
            }
        }
    }

    // ---------------------------------------------------------------- 事件入口

    /**
     * 通用递增入口：把统计键 counterKey 增加 amount，并检查该键下所有已达阈值的成就。
     * 所有玩法事件最终都汇聚到这里。
     */
    public static void onEvent(String counterKey, int amount) {
        if (counterKey == null || counterKey.isEmpty()) {
            return;
        }
        ensureMap();
        ensureCountersLoaded();
        final long value;
        synchronized (LOCK) {
            long cur = COUNTERS.containsKey(counterKey) ? COUNTERS.get(counterKey) : 0L;
            cur += Math.max(0, amount);
            COUNTERS.put(counterKey, cur);
            value = cur;
            countersDirty = true; // 延迟落盘
        }
        List<String> ids = BY_COUNTER.get(counterKey);
        if (ids == null) {
            return;
        }
        for (String id : ids) {
            Long th = ACH_THRESHOLD.get(id);
            if (th != null && value >= th.longValue()) {
                grantThresholds(id);
            }
        }
    }

    /** 阈值达成：机组级走全服授予，玩家级授予当前在线玩家（若有）。 */
    private static void grantThresholds(String id) {
        ensureMilestonesLoaded();
        if (GLOBAL.contains(id)) {
            awardGlobalById(id);
            return;
        }
        // 玩家级：若事件带了玩家，用 award(player,id)；否则退化为授予全体在线玩家
        MinecraftServer server = server();
        if (server == null) {
            return;
        }
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            grantTo(p, id);
        }
    }

    /** 时间线中心枢纽：六类事件汇聚，映射为 counter 递增 + 特殊判定。 */
    public static void onTimeline(String kind, String actor, String detail) {
        if (kind == null) {
            return;
        }
        try {
            if ("SCRAM".equals(kind)) {
                onEvent("scram", 1);
                awardGlobalById("safe_shutdown");
                resetCleanSince();
            } else if ("ALERT".equals(kind)) {
                onEvent("alert", 1);
                // 告警时间戳由 DutyTimeline.record 统一记录（lastAlertMs 在那里）
                resetCleanSince();
            } else if ("GUARD".equals(kind)) {
                onEvent("watch_fire", 1);
            } else if ("LINK".equals(kind)) {
                onEvent("link", 1);
            } else if ("CARTRIDGE".equals(kind)) {
                onEvent("cartridge", 1);
                if (detail != null && detail.toLowerCase(Locale.ROOT).contains("recipe")) {
                    onEvent("recipe_copy", 1);
                }
            } else if ("AUDIT".equals(kind)) {
                onEvent("audit", 1);
                if (detail != null && detail.toUpperCase(Locale.ROOT).contains("ISSUE")) {
                    onEvent("issue", 1);
                }
            }
        } catch (Throwable ignore) {
            // 成就不影响玩法
        }
    }

    // ---- 各专属事件入口（保留向后兼容，内部走 counter） ----

    public static void onScreenOpen(EntityPlayer player) {
        onEvent("screen_open", 1);
        if (player instanceof EntityPlayerMP) {
            grantTo((EntityPlayerMP) player, "first_shift");
        }
    }

    public static void onScreenOpenAfterAlarm(EntityPlayer player, long alarmAt) {
        if (alarmAt > 0L && System.currentTimeMillis() - alarmAt <= 30000L) {
            onEvent("alert_response", 1);
            if (player instanceof EntityPlayerMP) {
                grantTo((EntityPlayerMP) player, "quick_response");
            }
        }
    }

    public static void onStatusRead(EntityPlayer player) {
        onEvent("status_read", 1);
        if (player instanceof EntityPlayerMP) {
            grantTo((EntityPlayerMP) player, "read_the_gauge");
        }
    }

    public static void onGraphReplay(EntityPlayer player) {
        onEvent("graph_replay", 1);
        if (player instanceof EntityPlayerMP) {
            grantTo((EntityPlayerMP) player, "rewind");
        }
    }

    public static void onTraceHit(EntityPlayer player) {
        onEvent("trace", 1);
        if (player instanceof EntityPlayerMP) {
            grantTo((EntityPlayerMP) player, "silent_eye");
        }
    }

    public static void onVeto(EntityPlayer player) {
        onEvent("veto", 1);
        if (player instanceof EntityPlayerMP) {
            grantTo((EntityPlayerMP) player, "veto");
        }
    }

    public static void onRecipeCopy(String playerName) {
        onEvent("recipe_copy", 1);
    }

    public static void onCleanShift() {
        awardGlobalById("clean_shift");
    }

    public static void onScram(boolean melted) {
        if (!melted) {
            awardGlobalById("safe_shutdown");
        }
    }

    public static void onLink() {
        awardGlobalById("chain_of_command");
    }

    public static void onWatchGuard() {
        onEvent("watch_fire", 1);
    }

    public static void award(EntityPlayerMP player, String id) {
        if (id == null || id.isEmpty()) {
            return;
        }
        grantTo(player, id);
    }

    public static void awardByName(String name, String id) {
        if (id == null || id.isEmpty() || name == null) {
            return;
        }
        MinecraftServer server = server();
        if (server == null) {
            return;
        }
        EntityPlayerMP p = server.getPlayerList().getPlayerByUsername(name);
        if (p != null) {
            grantTo(p, id);
        }
    }

    /** 机组级：记全局里程碑 + 授予所有在线玩家。 */
    public static void awardGlobalById(String id) {
        if (id == null || id.isEmpty()) {
            return;
        }
        ensureMilestonesLoaded();
        synchronized (LOCK) {
            if (DONE.contains(id)) {
                return; // 幂等
            }
            DONE.add(id);
            saveMilestones();
        }
        MinecraftServer server = server();
        if (server == null) {
            return;
        }
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            grantTo(p, id);
        }
    }

    /** 玩家登录时补授全部已达成的机组级里程碑。 */
    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.player instanceof EntityPlayerMP)) {
            return;
        }
        ensureMilestonesLoaded();
        EntityPlayerMP p = (EntityPlayerMP) event.player;
        synchronized (LOCK) {
            for (String id : DONE) {
                grantTo(p, id);
            }
        }
    }

    /** 每 60 秒检查一次"零事故班次"。 */
    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastTickCheckMs < 60000L) {
            return;
        }
        lastTickCheckMs = now;
        // 计数器脏则落盘（60 秒一次，避免高频 IO）
        synchronized (LOCK) {
            if (countersDirty) {
                saveCounters();
                countersDirty = false;
            }
        }
        ensureMilestonesLoaded();
        synchronized (LOCK) {
            if (DONE.contains("clean_shift")) {
                return;
            }
        }
        if (now - cleanSince >= CLEAN_SHIFT_MS) {
            onCleanShift();
        }
    }

    /** 真正调用 1.12.2 advancement 授予 API。 */
    private static void grantTo(EntityPlayerMP player, String id) {
        try {
            MinecraftServer server = server();
            if (server == null) {
                return;
            }
            AdvancementManager manager = server.getAdvancementManager();
            if (manager == null) {
                return;
            }
            Advancement adv = manager.getAdvancement(new ResourceLocation(MOD, id));
            if (adv == null) {
                return;
            }
            PlayerAdvancements pa = player.getAdvancements();
            if (pa == null || pa.getProgress(adv).isDone()) {
                return;
            }
            pa.grantCriterion(adv, CRITERION);
        } catch (Throwable t) {
            com.jiezhirbmkmod.RbmkMonitorMod.warn(
                    "[rbmkachv] 授予 " + id + " 失败: " + t);
        }
    }

    // ---------------------------------------------------------------- 持久化

    private static MinecraftServer server() {
        return FMLCommonHandler.instance().getMinecraftServerInstance();
    }

    private static File countersFile() {
        MinecraftServer s = server();
        return s == null ? null : new File(s.getDataDirectory(), "rbmk_counters.dat");
    }

    private static File milestonesFile() {
        MinecraftServer s = server();
        return s == null ? null : new File(s.getDataDirectory(), "rbmk_milestones.dat");
    }

    private static void ensureCountersLoaded() {
        synchronized (LOCK) {
            if (countersLoaded) {
                return;
            }
            countersLoaded = true;
            File f = countersFile();
            if (f == null || !f.isFile()) {
                return;
            }
            try {
                Properties p = new Properties();
                FileInputStream in = new FileInputStream(f);
                try {
                    p.load(in);
                } finally {
                    in.close();
                }
                for (java.util.Enumeration<?> e = p.propertyNames(); e.hasMoreElements();) {
                    String k = String.valueOf(e.nextElement());
                    try {
                        COUNTERS.put(k, Long.parseLong(p.getProperty(k, "0").trim()));
                    } catch (NumberFormatException ignore) {
                        // 坏值跳过
                    }
                }
            } catch (Exception ex) {
                com.jiezhirbmkmod.RbmkMonitorMod.warn(
                        "[rbmkachv] rbmk_counters.dat 读取失败: " + ex);
            }
        }
    }

    private static void saveCounters() {
        File f = countersFile();
        if (f == null) {
            return;
        }
        try {
            Properties p = new Properties();
            for (Map.Entry<String, Long> e : COUNTERS.entrySet()) {
                p.setProperty(e.getKey(), String.valueOf(e.getValue().longValue()));
            }
            FileOutputStream out = new FileOutputStream(f);
            try {
                p.store(out, "RBMK achievement counters (rbmkachv)");
            } finally {
                out.close();
            }
        } catch (Exception ex) {
            com.jiezhirbmkmod.RbmkMonitorMod.warn(
                    "[rbmkachv] rbmk_counters.dat 写入失败: " + ex);
        }
    }

    private static void ensureMilestonesLoaded() {
        synchronized (LOCK) {
            if (milestonesLoaded) {
                return;
            }
            milestonesLoaded = true;
            File f = milestonesFile();
            if (f == null || !f.isFile()) {
                return;
            }
            try {
                Properties p = new Properties();
                FileInputStream in = new FileInputStream(f);
                try {
                    p.load(in);
                } finally {
                    in.close();
                }
                for (java.util.Enumeration<?> e = p.propertyNames(); e.hasMoreElements();) {
                    String k = String.valueOf(e.nextElement());
                    if ("1".equals(p.getProperty(k, "").trim())) {
                        DONE.add(k);
                    }
                }
            } catch (Exception ex) {
                com.jiezhirbmkmod.RbmkMonitorMod.warn(
                        "[rbmkachv] rbmk_milestones.dat 读取失败: " + ex);
            }
        }
    }

    private static void saveMilestones() {
        File f = milestonesFile();
        if (f == null) {
            return;
        }
        try {
            Properties p = new Properties();
            for (String id : DONE) {
                p.setProperty(id, "1");
            }
            FileOutputStream out = new FileOutputStream(f);
            try {
                p.store(out, "RBMK global milestones (rbmkachv)");
            } finally {
                out.close();
            }
        } catch (Exception ex) {
            com.jiezhirbmkmod.RbmkMonitorMod.warn(
                    "[rbmkachv] rbmk_milestones.dat 写入失败: " + ex);
        }
    }

    /** 供自检/终端查询：已达成的机组级里程碑（只读快照）。 */
    public static Set<String> achievedGlobal() {
        ensureMilestonesLoaded();
        synchronized (LOCK) {
            return Collections.unmodifiableSet(new HashSet<String>(DONE));
        }
    }

    /** 供自检：映射条目数。 */
    public static int mappedCount() {
        ensureMap();
        synchronized (LOCK) {
            return ACH_COUNTER.size();
        }
    }
}
