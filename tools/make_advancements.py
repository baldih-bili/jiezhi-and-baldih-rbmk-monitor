# -*- coding: utf-8 -*-
"""生成 RBMK 成就页（1.12.2 advancement）：根成就 + 12 项 JSON、背景图、lang 条目。

判定 trigger 统一用 minecraft:impossible —— 永不自然触发，完全由 AchievementTracker
在服务端代码里 grantCriterion(adv, "trigger") 手动授予。这样判定逻辑集中在 Java，
JSON 只负责页面结构与展示。
"""
import io, json, os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "src", "main", "resources")
ADV = os.path.join(RES, "data", "jiezhirbmkmod", "advancements")
LANG = os.path.join(RES, "assets", "jiezhirbmkmod", "lang")
TEXBG = os.path.join(RES, "assets", "jiezhirbmkmod", "textures", "gui",
                     "advancements", "backgrounds")
MOD = "jiezhirbmkmod"
BG = f"{MOD}:textures/gui/advancements/backgrounds/rbmk.png"

# (id, 中文名, 中文描述, 英文名, 英文描述, icon, group, hidden, parent)
# group 仅用于本脚本分组注释；hidden=true 用 display.hidden 隐藏判定
ROOT_ADV = dict(id="root", zh="RBMK 值班日志",
                zh_desc="HBM 核技术 · RBMK 反应堆监控值班成就",
                en="RBMK Duty Log", en_desc="Achievements of the RBMK reactor monitor",
                icon="jiezhirbmkmod:rbmk_monitor")

ITEMS = [
    # 一 · 上岗（玩家级）
    ("first_shift",     "初次值班",   "打开任意 RBMK 监控屏",              "First Shift",    "Open any RBMK monitor screen",        "jiezhirbmkmod:rbmk_screen",   False, "root"),
    ("in_hand",         "手握权柄",   "签发一张操作员工牌",                "In Good Hands",  "Issue an operator badge",             "jiezhirbmkmod:rbmk_issuer",   False, "first_shift"),
    ("read_the_gauge",  "读表人",     "在终端读取一次堆芯状态",            "Gauge Reader",   "Read the core status in terminal",    "jiezhirbmkmod:rbmk_pda",      False, "in_hand"),
    # 二 · 值守（玩家级）
    ("quick_response",  "告警即响应", "告警触发后 30 秒内打开对应监控屏",  "Quick Response", "Open the alarming screen within 30s", "jiezhirbmkmod:rbmk_alarm_light", False, "read_the_gauge"),
    ("watcher",         "守望者",     "配置一条 watch 规则并触发自动动作", "The Watcher",    "Trigger a watch automation rule",     "jiezhirbmkmod:rbmk_patrol",   False, "quick_response"),
    ("rewind",          "倒带",       "用滚轮回放一次曲线历史",            "Rewind",         "Replay graph history with the wheel", "jiezhirbmkmod:rbmk_graph",    False, "watcher"),
    # 三 · 机组荣誉（机组级，全服授予）
    ("safe_shutdown",   "安全停堆",   "完成一次 AZ-5 紧急停堆且堆芯未熔毁", "Safe Shutdown",  "Complete an AZ-5 SCRAM without meltdown", "jiezhirbmkmod:rbmk_siren_blue", False, "rewind"),
    ("clean_shift",     "零事故班次", "连续 24 小时无告警或停堆",          "Clean Shift",    "24h with no alert or SCRAM",          "jiezhirbmkmod:rbmk_monitor",  False, "safe_shutdown"),
    ("chain_of_command","令行禁止",   "完成一次跨维度链接下发",            "Chain of Command", "Complete a cross-dimension LINK",    "jiezhirbmkmod:rbmk_router",   False, "clean_shift"),
    # 四 · 暗档（隐藏）
    ("silent_eye",      "无声之眼",   "用 /rbmktrace 命中一次入侵痕迹",    "Silent Eye",     "Trace an intrusion with /rbmktrace",  "jiezhirbmkmod:rbmk_probe",    True,  "chain_of_command"),
    ("veto",            "否决者",     "在攻击审批中投出否决票",            "The Veto",       "Cast a veto in an attack approval",   "jiezhirbmkmod:rbmk_op_card",  True,  "silent_eye"),
    ("carbon_copy",     "一比一复刻", "用配方模板卡复制整套屏配置",        "Carbon Copy",    "Clone a screen setup with a recipe card", "jiezhirbmkmod:rbmk_recipe_card", True, "veto"),
]


def adv_json(parent, icon, title, desc, background=None, hidden=False):
    disp = {
        "icon": {"item": icon},
        "title": {"translate": title},
        "description": {"translate": desc},
        "show_toast": True,
        "announce_to_chat": True,
    }
    if background:
        disp["background"] = background
    if hidden:
        disp["hidden"] = True
    return {
        "parent": parent,
        "display": disp,
        "criteria": {"trigger": {"trigger": "minecraft:impossible"}},
    }


def key(id_):
    return f"advancement.{MOD}.{id_}"


def main():
    os.makedirs(ADV, exist_ok=True)
    os.makedirs(TEXBG, exist_ok=True)

    # 根成就（单开一页）
    root = adv_json("minecraft:root", ROOT_ADV["icon"],
                    key(ROOT_ADV["id"]) + ".title",
                    key(ROOT_ADV["id"]) + ".description",
                    background=BG)
    with io.open(os.path.join(ADV, "root.json"), "w", encoding="utf-8") as f:
        f.write(json.dumps(root, ensure_ascii=False, indent=2))

    for (id_, zh, zhd, en, end, icon, hidden, parent) in ITEMS:
        obj = adv_json(f"{MOD}:{parent}" if parent != "root" else f"{MOD}:root",
                       icon, key(id_) + ".title", key(id_) + ".description",
                       hidden=hidden)
        with io.open(os.path.join(ADV, id_ + ".json"), "w", encoding="utf-8") as f:
            f.write(json.dumps(obj, ensure_ascii=False, indent=2))

    # lang 条目（追加，去重）
    def update_lang(path, entries):
        with io.open(path, "r", encoding="utf-8") as f:
            lines = f.read().splitlines()
        existing = set()
        for ln in lines:
            if "=" in ln:
                existing.add(ln.split("=", 1)[0])
        added = 0
        with io.open(path, "a", encoding="utf-8", newline="\n") as f:
            for k, v in entries:
                if k not in existing:
                    f.write(f"{k}={v}\n")
                    added += 1
        return added

    zh_entries = [(key(ROOT_ADV["id"]) + ".title", ROOT_ADV["zh"]),
                  (key(ROOT_ADV["id"]) + ".description", ROOT_ADV["zh_desc"])]
    en_entries = [(key(ROOT_ADV["id"]) + ".title", ROOT_ADV["en"]),
                  (key(ROOT_ADV["id"]) + ".description", ROOT_ADV["en_desc"])]
    for (id_, zh, zhd, en, end, icon, hidden, parent) in ITEMS:
        zh_entries.append((key(id_) + ".title", zh))
        zh_entries.append((key(id_) + ".description", zhd))
        en_entries.append((key(id_) + ".title", en))
        en_entries.append((key(id_) + ".description", end))

    a = update_lang(os.path.join(LANG, "zh_cn.lang"), zh_entries)
    b = update_lang(os.path.join(LANG, "en_us.lang"), en_entries)
    print(f"advancement JSON: {len(ITEMS)+1} 个 -> {ADV}")
    print(f"lang 追加: zh_cn +{a}, en_us +{b}")
    print(f"隐藏成就: {[i[0] for i in ITEMS if i[6]]}")

    # 背景图（64x64，MC advancement 背景会被拉伸；深色网格 + 橙警示条 + R 标记）
    try:
        from PIL import Image, ImageDraw
        S = 256
        im = Image.new("RGB", (S, S), (4, 10, 16))
        d = ImageDraw.Draw(im)
        for g in range(0, S, 16):
            d.line((g, 0, g, S), fill=(14, 30, 42))
            d.line((0, g, S, g), fill=(14, 30, 42))
        for y in (28, 228):
            d.rectangle((0, y, S, y + 8), fill=(255, 160, 50))
        for y in (36, 220):
            d.rectangle((0, y, S, y + 2), fill=(90, 55, 20))
        d.rectangle((64, 80, 192, 176), outline=(72, 214, 255), width=4)
        d.rectangle((80, 96, 176, 160), outline=(72, 214, 255), width=2)
        d.line((128, 104, 128, 152), fill=(72, 214, 255), width=3)
        d.line((88, 128, 168, 128), fill=(72, 214, 255), width=3)
        im.save(os.path.join(TEXBG, "rbmk.png"))
        print("背景图 -> rbmk.png (256x256)")
    except ImportError:
        print("PIL 不可用，跳过背景图生成")


if __name__ == "__main__":
    main()
