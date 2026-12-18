package com.jiezhirbmkmod.dfc;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.FMLCommonHandler;

/**
 * v18.8 值班时间线：把散落在审计日志、告警状态机、防护链里的事件收成一条
 * 可按时间回看的流水。
 *
 * <p>数据落盘在存档目录的 {@code rbmk_timeline.jsonl}，每行一条 JSON，追加写、
 * 崩服不丢；内存保留最近 {@link #CAPACITY} 条供终端与 GUI 即时查询。
 * 所有方法都吞掉 IO 异常 —— 时间线是旁观者，绝不能拖垮反应堆操作。</p>
 */
public final class DutyTimeline {

    /** 一条时间线事件（Gson 直接序列化，字段名即 JSON 键） */
    public static final class Event {
        public long time;
        public String kind = "";
        public String actor = "";
        public String detail = "";
        public int dim;
        public int x;
        public int y;
        public int z;

        public Event() {
        }

        public Event(long time, String kind, String actor, String detail, int dim, BlockPos pos) {
            this.time = time;
            this.kind = cap(kind, 24);
            this.actor = cap(actor, 40);
            this.detail = cap(detail, 240);
            this.dim = dim;
            if (pos != null) {
                this.x = pos.getX();
                this.y = pos.getY();
                this.z = pos.getZ();
            }
        }

        /** 终端一行显示（时间 + 类别 + 操作者 + 详情）。 */
        public String line() {
            String stamp = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT).format(new Date(this.time));
            String who = this.actor == null || this.actor.isEmpty() ? "SYSTEM" : this.actor;
            String where = (this.x == 0 && this.y == 0 && this.z == 0) ? ""
                    : " @" + this.x + "," + this.y + "," + this.z + " dim" + this.dim;
            return "[" + stamp + "] [" + cap(this.kind, 12) + "] " + who
                    + " " + (this.detail == null ? "" : this.detail) + where;
        }

        private static String cap(String s, int n) {
            if (s == null) {
                return "";
            }
            return s.length() <= n ? s : s.substring(0, n);
        }
    }

    private static final int CAPACITY = 500;
    private static final Object LOCK = new Object();
    private static final Deque<Event> EVENTS = new ArrayDeque<Event>();
    private static final Gson GSON = new Gson();
    private static File storeFile;
    private static boolean loaded;
    private static boolean warned;
    /** v18.9 最近一次 ALERT 时刻（毫秒），供"告警即响应"成就判定 */
    private static volatile long lastAlertMs;

    /** 最近一次告警时刻（毫秒），无告警则为 0。 */
    public static long lastAlertMs() {
        return lastAlertMs;
    }

    private DutyTimeline() {
    }

    // ---------------------------------------------------------------- 落盘

    private static File store() {
        if (storeFile != null) {
            return storeFile;
        }
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null) {
            return null;
        }
        storeFile = new File(server.getDataDirectory(), "rbmk_timeline.jsonl");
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
        try (BufferedReader r = new BufferedReader(new java.io.InputStreamReader(
                new java.io.FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                try {
                    Event e = GSON.fromJson(line, Event.class);
                    if (e != null && e.time > 0L) {
                        EVENTS.addLast(e);
                    }
                } catch (Throwable ignored) {
                    // 单行坏掉就跳过，不让整条时间线失效
                }
            }
            while (EVENTS.size() > CAPACITY) {
                EVENTS.removeFirst();
            }
        } catch (Throwable t) {
            warnOnce("timeline load failed: " + t);
        }
    }

    private static void warnOnce(String text) {
        if (!warned) {
            warned = true;
            System.out.println("[jiezhirbmkmod] " + text);
        }
    }

    /** 记一条事件；kind 用大写短词，如 AUDIT / ALERT / SCRAM / GUARD / LINK / CARTRIDGE。 */
    public static void record(String kind, String actor, String detail, World world, BlockPos pos) {
        // v18.9 值班日志成就：中心枢纽挂钩，六类事件全覆盖（隔离异常，绝不影响日志）
        try {
            AchievementTracker.onTimeline(kind, actor, detail);
        } catch (Throwable ignore) {
            // 成就失败不影响玩法
        }
        // ALERT 时间戳供"告警即响应"判定（30s 内打开告警屏）
        if ("ALERT".equals(kind)) {
            lastAlertMs = System.currentTimeMillis();
        }
        int dim = world == null ? 0 : world.provider.getDimension();
        Event e = new Event(System.currentTimeMillis(), kind, actor, detail, dim, pos);
        synchronized (LOCK) {
            loadIfNeeded();
            EVENTS.addLast(e);
            while (EVENTS.size() > CAPACITY) {
                EVENTS.removeFirst();
            }
            File f = store();
            if (f == null) {
                return;
            }
            try {
                File dir = f.getParentFile();
                if (dir != null && !dir.exists()) {
                    dir.mkdirs();
                }
                try (FileWriter w = new FileWriter(f, true)) {
                    w.write(GSON.toJson(e));
                    w.write('\n');
                }
            } catch (Throwable t) {
                warnOnce("timeline append failed: " + t);
            }
        }
    }

    /** 最近 n 条，新的在后。 */
    public static List<Event> snapshot(int n) {
        synchronized (LOCK) {
            loadIfNeeded();
            int count = Math.max(0, Math.min(n, EVENTS.size()));
            List<Event> out = new ArrayList<Event>(count);
            java.util.Iterator<Event> it = EVENTS.descendingIterator();
            while (out.size() < count && it.hasNext()) {
                out.add(0, it.next());
            }
            return out;
        }
    }

    public static String toJson(int n) {
        try {
            return GSON.toJson(snapshot(n));
        } catch (Throwable t) {
            return "[]";
        }
    }

    /** 从 JSON 恢复（客户端 GUI 用，不写盘）。 */
    public static List<Event> fromJson(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new ArrayList<Event>();
        }
        try {
            List<Event> out = GSON.fromJson(json, new TypeToken<List<Event>>() { }.getType());
            return out == null ? new ArrayList<Event>() : out;
        } catch (Throwable t) {
            return new ArrayList<Event>();
        }
    }

    /** 导出 CSV + HTML 到游戏目录的 rbmk_export，返回给玩家的提示文本。 */
    public static String export() {
        List<Event> all = snapshot(CAPACITY);
        MinecraftServer server = FMLCommonHandler.instance().getMinecraftServerInstance();
        File dir = server == null ? new File("rbmk_export") : new File(server.getDataDirectory(), "rbmk_export");
        try {
            if (!dir.exists()) {
                dir.mkdirs();
            }
            File csv = new File(dir, "duty_timeline.csv");
            try (FileWriter w = new FileWriter(csv, false)) {
                w.write("time,kind,actor,dimension,x,y,z,detail\n");
                for (Event e : all) {
                    w.write(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(new Date(e.time))
                            + "," + csv(e.kind) + "," + csv(e.actor) + "," + e.dim + ","
                            + e.x + "," + e.y + "," + e.z + "," + csv(e.detail) + "\n");
                }
            }
            File html = new File(dir, "duty_timeline.html");
            try (FileWriter w = new FileWriter(html, false)) {
                w.write("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><title>RBMK Duty Timeline</title>"
                        + "<style>body{background:#15181c;color:#d8dee9;font:13px monospace;padding:20px}"
                        + "table{border-collapse:collapse;width:100%}td,th{border-bottom:1px solid #333;padding:4px 8px;text-align:left}"
                        + "th{color:#8be9fd}.crit{color:#ff5555}.warn{color:#f1fa8c}</style></head><body>"
                        + "<h2>RBMK 值班时间线</h2><table><tr><th>时间</th><th>类别</th><th>操作者</th><th>位置</th><th>详情</th></tr>");
                for (Event e : all) {
                    String cls = ("SCRAM".equals(e.kind) || "ALERT".equals(e.kind) || "LINK".equals(e.kind))
                            ? " class=\"crit\"" : (("GUARD".equals(e.kind) || "AUDIT".equals(e.kind))
                                    ? " class=\"warn\"" : "");
                    w.write("<tr" + cls + "><td>" + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
                            .format(new Date(e.time)) + "</td><td>" + html(e.kind) + "</td><td>"
                            + html(e.actor) + "</td><td>dim" + e.dim + " " + e.x + "," + e.y + ","
                            + e.z + "</td><td>" + html(e.detail) + "</td></tr>");
                }
                w.write("</table></body></html>");
            }
            return "Exported " + all.size() + " event(s) to " + csv.getAbsolutePath()
                    + " and " + html.getAbsolutePath();
        } catch (Throwable t) {
            return "Export failed: " + t;
        }
    }

    private static String csv(String s) {
        if (s == null) {
            return "";
        }
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    private static String html(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
