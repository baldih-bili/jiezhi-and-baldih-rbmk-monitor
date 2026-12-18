# -*- coding: utf-8 -*-
"""生成 1000+ 值班日志成就：读子代理产出的名字 → 去重筛选 → 分配 counter/阈值 → JSON/lang/map。

设计：
- 4 个主题名字文件（watch/reactor/security/network），每个 280 条，共 1120。
- 去重 + 有效性筛选后取 ≥1000 条。
- 每条成就绑定一个 counter key + 阈值；阈值按该 counter 内的序号递进（可达成曲线）。
- 机组级 3 项（safe_shutdown/clean_shift/chain_of_command）与隐藏 3 项保留原 id。
- 产出 achievements JSON + lang + achievement_map.txt（供 Java 引擎读取）。
"""
import io, json, os, re, hashlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "src", "main", "resources")
ADV = os.path.join(RES, "data", "jiezhirbmkmod", "advancements")
LANG = os.path.join(RES, "assets", "jiezhirbmkmod", "lang")
TOOLS = os.path.join(ROOT, "tools")
MAP = os.path.join(RES, "data", "jiezhirbmkmod", "achievement_map.txt")
MOD = "jiezhirbmkmod"
BG = f"{MOD}:textures/gui/advancements/backgrounds/rbmk.png"

NAME_FILES = {
    "watch":    ("_names_watch.json",    ["screen_open", "status_read", "alert_response", "graph_replay"]),
    "reactor":  ("_names_reactor.json",  ["scram", "watch_fire", "rods", "cmd_void"]),
    "security": ("_names_security.json", ["issue", "audit", "veto", "trace"]),
    "network":  ("_names_network.json",  ["link", "cartridge", "recipe_copy", "cmd_bind"]),
}
ICON_POOL = ["rbmk_monitor", "rbmk_screen", "rbmk_pda", "rbmk_probe", "rbmk_patrol",
             "rbmk_graph", "rbmk_alarm_light", "rbmk_issuer", "rbmk_op_card",
             "rbmk_router", "rbmk_recipe_card", "rbmk_data_cartridge", "rbmk_siren_blue",
             "rbmk_patrol", "rbmk_config_card", "rbmk_laptop", "rbmk_monitor_real",
             "rbmk_graph_real", "rbmk_custom", "rbmk_refresh_tuner"]

# 递增阈值序列（第 n 个成就的达成阈值）；覆盖从入门到海量
THRESHOLDS = [1, 2, 3, 5, 8, 12, 20, 30, 50, 75, 100, 150, 200, 300, 500, 750,
              1000, 1500, 2000, 3000, 5000, 7500, 10000, 15000, 20000, 30000,
              50000, 75000, 100000, 150000, 200000, 300000, 500000, 750000,
              1000000, 1500000, 2000000, 3000000, 5000000, 7500000,
              10000000, 15000000, 20000000, 30000000, 50000000, 75000000,
              100000000]


def threshold_for(n):
    """第 n 个（0-based）成就的阈值：表内查表，表外每级 +1 亿（线性，可达成）。"""
    if n < len(THRESHOLDS):
        return THRESHOLDS[n]
    return THRESHOLDS[-1] + (n - len(THRESHOLDS) + 1) * 100000000


def clean(s):
    if not isinstance(s, str):
        return ""
    return re.sub(r"\s+", " ", s).strip()


def slug(text, used):
    """用名字的拼音/ASCII 或哈希生成稳定唯一 id。"""
    base = re.sub(r"[^a-z0-9]+", "_", text.lower()).strip("_")
    if not base:
        base = "achv_" + hashlib.md5(text.encode("utf-8")).hexdigest()[:8]
    if base in used:
        base = base + "_" + hashlib.md5(text.encode("utf-8")).hexdigest()[:6]
    used.add(base)
    return base


def load_names():
    all_names = []
    per_theme = {}
    for theme, (fn, counters) in NAME_FILES.items():
        p = os.path.join(TOOLS, fn)
        if not os.path.isfile(p):
            print(f"  缺失 {fn}，跳过")
            per_theme[theme] = []
            continue
        data = json.load(io.open(p, encoding="utf-8"))
        per_theme[theme] = data
        print(f"  {fn}: {len(data)} 条")
        all_names.extend((theme, x) for x in data)
    return all_names, per_theme


def dedupe(names):
    seen_zh, seen_en, out = set(), set(), []
    for theme, x in names:
        zh = clean(x.get("zh"))
        en = clean(x.get("en"))
        if not zh or not en or len(zh) < 2 or len(zh) > 12 or len(en) < 3:
            continue
        if zh in seen_zh or en.lower() in seen_en:
            continue
        seen_zh.add(zh)
        seen_en.add(en.lower())
        out.append((theme, x))
    return out


def adv_json(parent, icon, title, desc, hidden=False):
    disp = {"icon": {"item": icon}, "title": {"translate": title},
            "description": {"translate": desc}, "show_toast": True,
            "announce_to_chat": True}
    if hidden:
        disp["hidden"] = True
    # 根成就有特殊背景，这里只生成子成就
    return {"parent": parent, "display": disp,
            "criteria": {"trigger": {"trigger": "minecraft:impossible"}}}


def main():
    print("读取名字文件：")
    names, per_theme = load_names()
    print(f"合计 {len(names)} 条原始 → 去重筛选...")
    names = dedupe(names)
    print(f"去重后 {len(names)} 条")

    if len(names) < 1000:
        print(f"[FAIL] 有效名字不足 1000（{len(names)}），需要子代理补充")
        return 1

    # 只取前 1008（8 条余量给特殊项）
    names = names[:1008]

    os.makedirs(ADV, exist_ok=True)
    # 清掉旧的成就 JSON（保留 root 会重写）
    for f in glob_json(ADV):
        os.remove(f)

    used_ids = set()
    zh_lines, en_lines = [], []
    map_lines = ["# achievement_id|counter_key|threshold"]
    counter_seen = {}   # counter key -> 已分配数量

    # 根成就
    root = {"parent": "minecraft:root",
            "display": {"icon": {"item": f"{MOD}:rbmk_monitor"},
                        "title": {"translate": f"advancement.{MOD}.root.title"},
                        "description": {"translate": f"advancement.{MOD}.root.description"},
                        "background": BG, "show_toast": True, "announce_to_chat": True},
            "criteria": {"trigger": {"trigger": "minecraft:impossible"}}}
    write_json(os.path.join(ADV, "root.json"), root)
    zh_lines += [f"advancement.{MOD}.root.title=RBMK 值班日志",
                 f"advancement.{MOD}.root.description=HBM 核技术 · RBMK 反应堆监控值班成就（1000+）"]
    en_lines += [f"advancement.{MOD}.root.title=RBMK Duty Log",
                 f"advancement.{MOD}.root.description=1000+ achievements of the RBMK reactor monitor"]

    # 固定 id：与 Java 判定入口硬编码的 id 一致，共 12 项（含原 12 项成就）
    special = {
        "first_shift": ("初次值班", "First Shift", "打开任意 RBMK 监控屏", "Open any RBMK monitor screen"),
        "in_hand": ("手握权柄", "In Good Hands", "签发一张操作员工牌", "Issue an operator badge"),
        "read_the_gauge": ("读表人", "Gauge Reader", "在终端读取一次堆芯状态", "Read the core status in terminal"),
        "quick_response": ("告警即响应", "Quick Response", "告警触发后 30 秒内打开告警屏", "Open the alarming screen within 30s"),
        "watcher": ("守望者", "The Watcher", "配置 watch 规则并触发自动动作", "Trigger a watch automation rule"),
        "rewind": ("倒带", "Rewind", "用滚轮回放一次曲线历史", "Replay graph history with the wheel"),
        "safe_shutdown": ("安全停堆", "Safe Shutdown", "完成一次 AZ-5 紧急停堆且堆芯未熔毁", "Complete an AZ-5 SCRAM without meltdown"),
        "clean_shift": ("零事故班次", "Clean Shift", "连续 24 小时无告警或停堆", "24h with no alert or SCRAM"),
        "chain_of_command": ("令行禁止", "Chain of Command", "完成一次跨维度链接下发", "Complete a cross-dimension LINK"),
        "silent_eye": ("无声之眼", "Silent Eye", "用 /rbmktrace 命中入侵痕迹", "Trace an intrusion with /rbmktrace"),
        "veto": ("否决者", "The Veto", "在攻击审批中投否决票", "Cast a veto in an attack approval"),
        "carbon_copy": ("一比一复刻", "Carbon Copy", "用配方模板卡复制整套屏配置", "Clone a screen setup with a recipe card"),
    }
    special_counters = {
        "first_shift": ("screen_open", 1), "in_hand": ("issue", 1),
        "read_the_gauge": ("status_read", 1), "quick_response": ("alert_response", 1),
        "watcher": ("watch_fire", 1), "rewind": ("graph_replay", 1),
        "safe_shutdown": ("scram", 1), "clean_shift": ("clean_shift", 1),
        "chain_of_command": ("link", 1), "silent_eye": ("trace", 1),
        "veto": ("veto", 1), "carbon_copy": ("recipe_copy", 1),
    }
    created = []
    # 链式 parent：每个 counter 维度一条链，chain_tail[ck] 是该链当前最后一个成就 id。
    # 阈值1的特殊项作链头(parent=root)，后续同维度成就 parent=链尾，形成"做完一个解锁升级版"。
    chain_tail = {}
    for sid, (zh, en, zhd, end) in special.items():
        used_ids.add(sid)
        hidden = sid in ("silent_eye", "veto", "carbon_copy")
        ck, th = special_counters[sid]
        parent = chain_tail.get(ck, "root")  # 链头挂 root，后续挂链尾
        write_json(os.path.join(ADV, sid + ".json"),
                   adv_json(f"{MOD}:{parent}", f"{MOD}:rbmk_monitor",
                            f"advancement.{MOD}.{sid}.title",
                            f"advancement.{MOD}.{sid}.description", hidden))
        zh_lines += [f"advancement.{MOD}.{sid}.title={zh}", f"advancement.{MOD}.{sid}.description={zhd}"]
        en_lines += [f"advancement.{MOD}.{sid}.title={en}", f"advancement.{MOD}.{sid}.description={end}"]
        map_lines.append(f"{sid}|{ck}|{th}")
        counter_seen[ck] = counter_seen.get(ck, 0) + 1  # 占位，避免 AI 成就撞阈值 1
        chain_tail[ck] = sid
        created.append(sid)

    # 其余成就：按主题轮询分配 counter，阈值按 counter 内序号递进
    theme_names = {t: [x for tt, x in names if tt == t] for t in NAME_FILES}
    theme_counters = {t: c for t, (_, c) in NAME_FILES.items()}
    # 轮询主题，保证各主题均衡
    order = []
    maxlen = max(len(v) for v in theme_names.values())
    for i in range(maxlen):
        for t in NAME_FILES:
            if i < len(theme_names[t]):
                order.append((t, theme_names[t][i]))

    # 先给每个 AI 成就分配 (counter, 阈值)，收集到按 counter 分组的桶
    buckets = {}   # ck -> [(th, theme, x, aid, zh, en, zhd, end)]
    for theme, x in order:
        if len(created) + sum(len(v) for v in buckets.values()) >= 1012:
            break
        zh = clean(x.get("zh")); en = clean(x.get("en"))
        zhd = clean(x.get("desc_zh")) or f"达成条件：{zh}"
        end = clean(x.get("desc_en")) or f"Earn the {en} achievement"
        aid = slug(en, used_ids)
        counters = theme_counters[theme]
        ck = min(counters, key=lambda c: counter_seen.get(c, 0))
        n = counter_seen.get(ck, 0)
        th = threshold_for(n)
        counter_seen[ck] = n + 1
        buckets.setdefault(ck, []).append((th, theme, x, aid, zh, en, zhd, end))

    # 逐条链按阈值升序生成，parent = 链上前一个成就（chain_tail）
    idx = 0
    for ck in sorted(buckets.keys()):
        for (th, theme, x, aid, zh, en, zhd, end) in sorted(buckets[ck], key=lambda t: t[0]):
            if len(created) >= 1012:
                break
            parent = chain_tail.get(ck, "root")
            icon = f"{MOD}:{ICON_POOL[idx % len(ICON_POOL)]}"
            write_json(os.path.join(ADV, aid + ".json"),
                       adv_json(f"{MOD}:{parent}", icon,
                                f"advancement.{MOD}.{aid}.title",
                                f"advancement.{MOD}.{aid}.description"))
            zh_lines += [f"advancement.{MOD}.{aid}.title={zh}", f"advancement.{MOD}.{aid}.description={zhd}"]
            en_lines += [f"advancement.{MOD}.{aid}.title={en}", f"advancement.{MOD}.{aid}.description={end}"]
            map_lines.append(f"{aid}|{ck}|{th}")
            chain_tail[ck] = aid
            created.append(aid)
            idx += 1

    # 写 map
    with io.open(MAP, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(map_lines) + "\n")

    # 追加 lang（去重）
    append_lang(os.path.join(LANG, "zh_cn.lang"), zh_lines)
    append_lang(os.path.join(LANG, "en_us.lang"), en_lines)

    print(f"生成成就 {len(created)} 个（含 root 共 {len(created)+1} JSON）")
    print(f"counter 维度 {len(counter_seen)} 个: {dict(counter_seen)}")
    print(f"map -> {MAP}")
    return 0


def glob_json(d):
    import glob
    return glob.glob(os.path.join(d, "*.json"))


def write_json(path, obj):
    with io.open(path, "w", encoding="utf-8") as f:
        f.write(json.dumps(obj, ensure_ascii=False, indent=2))


def append_lang(path, lines):
    # 先清掉旧的 advancement 键（重生成时名字可能变），保留其它 lang
    prefix = f"advancement.{MOD}."
    with io.open(path, "r", encoding="utf-8") as f:
        keep = [ln for ln in f if not ln.startswith(prefix)]
        existing = set()
        for ln in keep:
            if "=" in ln:
                existing.add(ln.split("=", 1)[0].strip())
    with io.open(path, "w", encoding="utf-8", newline="\n") as f:
        f.writelines(keep)
    added = 0
    with io.open(path, "a", encoding="utf-8", newline="\n") as f:
        for ln in lines:
            k = ln.split("=", 1)[0]
            if k not in existing:
                f.write(ln + "\n")
                existing.add(k)
                added += 1
    print(f"  {os.path.basename(path)} +{added}")


if __name__ == "__main__":
    raise SystemExit(main())
