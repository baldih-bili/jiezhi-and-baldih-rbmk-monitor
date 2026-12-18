# -*- coding: utf-8 -*-
"""值班日志成就系统自检哨兵（1000+ 版）：验证 JSON、lang、map、Java 引擎映射一致性。

无 JDK/无 MC 环境也能跑（纯 Python），每次改动后可重复回归。
退出码 0 = 全通过；非 0 = 有失败。
"""
import glob, io, json, os, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "src", "main", "resources")
ADV = os.path.join(RES, "data", "jiezhirbmkmod", "advancements")
MAP = os.path.join(RES, "data", "jiezhirbmkmod", "achievement_map.txt")
LANG = os.path.join(RES, "assets", "jiezhirbmkmod", "lang")
TRACKER = os.path.join(ROOT, "src", "main", "java", "com", "jiezhirbmkmod", "dfc",
                       "AchievementTracker.java")
MIN_ACHIEVEMENTS = 1000
SPECIAL = {
    "safe_shutdown": ("机组级", "scram"), "clean_shift": ("机组级", "clean_shift"),
    "chain_of_command": ("机组级", "link"), "silent_eye": ("隐藏", "trace"),
    "veto": ("隐藏", "veto"), "carbon_copy": ("隐藏", "recipe_copy"),
}
GLOBAL = {"safe_shutdown", "clean_shift", "chain_of_command"}
HIDDEN = {"silent_eye", "veto", "carbon_copy"}

fail = []


def check(cond, msg):
    if not cond:
        fail.append(msg)


def main():
    js = {}
    for f in glob.glob(os.path.join(ADV, "*.json")):
        d = json.load(io.open(f, encoding="utf-8"))
        js[os.path.basename(f)[:-5]] = d
    n = len(js) - 1  # 除 root
    print(f"成就 JSON: {n} 项 (+root)")
    check(n >= MIN_ACHIEVEMENTS, f"成就数量不足 {MIN_ACHIEVEMENTS}（实际 {n}）")

    for k, d in js.items():
        check("parent" in d and "display" in d and "criteria" in d,
              f"{k} 缺 parent/display/criteria")
        check(d.get("criteria", {}).get("trigger", {}).get("trigger")
              == "minecraft:impossible", f"{k} trigger 非 impossible")
        if k != "root":
            check(d["parent"].split(":")[-1] in js, f"{k} parent 断链")
        hidden = bool(d["display"].get("hidden"))
        check(hidden == (k in HIDDEN), f"{k} hidden 标记不符")

    # map 对齐
    mp = {}
    for line in io.open(MAP, encoding="utf-8"):
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        p = line.split("|")
        if len(p) != 3:
            fail.append(f"map 行格式错误: {line}")
            continue
        mp[p[0]] = (p[1], int(p[2]))
    ids = set(js) - {"root"}
    check(set(mp) == ids, f"map/JSON id 不齐: 缺 {len(ids-set(mp))}, 多 {len(set(mp)-ids)}")
    print(f"map 条目: {len(mp)}")

    # 链式 parent 验证：同一 counter 的成就按阈值升序，parent 指向前一个（链头挂 root）
    from collections import defaultdict
    by_counter = defaultdict(list)
    for aid, (ck, th) in mp.items():
        by_counter[ck].append((th, aid))
    chain_breaks = 0
    for ck, items in by_counter.items():
        items.sort()
        for i, (th, aid) in enumerate(items):
            parent = js[aid]["parent"].split(":")[-1]
            expected = "root" if i == 0 else items[i - 1][1]
            if parent != expected:
                chain_breaks += 1
                if chain_breaks <= 5:
                    fail.append(f"{ck} 链断裂: {aid} parent={parent} 期望={expected}")
    check(chain_breaks == 0, f"成就链断裂 {chain_breaks} 处")
    print(f"成就链: {len(by_counter)} 条, 断链 {chain_breaks} 处")

    # 特殊项 counter 正确
    for sid, (_, ck) in SPECIAL.items():
        check(sid in mp and mp[sid][0] == ck, f"特殊项 {sid} counter 错")

    # 阈值递增且为正
    for k, (ck, th) in mp.items():
        check(th > 0, f"{k} 阈值非正")

    # lang 键
    zh = io.open(os.path.join(LANG, "zh_cn.lang"), encoding="utf-8").read()
    en = io.open(os.path.join(LANG, "en_us.lang"), encoding="utf-8").read()
    miss = []
    for k in js:
        for suf in ("title", "description"):
            key = f"advancement.jiezhirbmkmod.{k}.{suf}"
            if key not in zh or key not in en:
                miss.append(key)
    check(not miss, f"lang 缺 {len(miss)} 键，样例 {miss[:3]}")
    print(f"lang 键: 检查 {len(js)*2} 条")

    # Java 引擎关键 API
    java = io.open(TRACKER, encoding="utf-8").read()
    for token in ("onEvent", "grantCriterion", "getAdvancement", "achievement_map.txt",
                  "rbmk_counters.dat", "rbmk_milestones.dat", "BY_COUNTER"):
        check(token in java, f"Java 引擎缺 {token}")

    if fail:
        print(f"[FAIL] {len(fail)} 项问题:")
        for m in fail[:20]:
            print("  -", m)
        sys.exit(1)
    print(f"[OK] 成就系统自检通过：{n} 成就, {len(mp)} 映射, "
          f"{len(GLOBAL)} 机组级, {len(HIDDEN)} 隐藏, 阈值 {min(t for _,t in mp.values())}~{max(t for _,t in mp.values())}")


if __name__ == "__main__":
    main()
