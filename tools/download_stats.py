#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""统计 RBMK Monitor 两端 release 下载量，并区分「验证下载」与「真实下载」。

背景：历史上每次发版都用 curl GET 拉一次 jar/src.zip 验证直链 HTTP 200，
这些 GET 会被 GitHub 计入 download_count，混在真实用户下载里。

用法：
  python tools/download_stats.py                 # 统计（自动按规则扣减验证下载）
  python tools/download_stats.py --no-deduct     # 显示原始下载数（不扣减）
  python tools/download_stats.py --json out.json # 同时导出 JSON
  python tools/download_stats.py --gitee-token T # 传 Gitee token 查 star（可选）

验证下载判定规则（可用 --verified 覆盖）：
  某个 release 的 jar + src.zip 下载数都 >= 1 且完全相等时，各扣 1 次。
  这对应「一次 GET 验证拉了 jar 和 src 各一次」的历史行为。
  早期版本只有 jar、没有 src 的，若 jar 下载数 <= 4 则视为验证下载全扣。

注意：Gitee 开放 API 不返回附件下载计数（只有 name + browser_download_url），
因此 Gitee 侧只能显示 star/watch，无法统计下载量——这是平台限制，不是 0。
"""
import argparse
import json
import subprocess
import sys
from collections import OrderedDict

GITHUB_REPO = "baldih-bili/jiezhi-and-baldih-rbmk-monitor"
GITEE_REPO = "baldih/jiezhi-and-baldih-rbmk-monitor"
GH_API = "https://api.github.com/repos/%s/releases?per_page=100" % GITHUB_REPO
GITEE_API = "https://gitee.com/api/v5/repos/%s/releases?per_page=100" % GITEE_REPO
GITEE_REPO_API = "https://gitee.com/api/v5/repos/%s" % GITEE_REPO


def curl_json(url, token=None, gitee=False):
    cmd = ["curl", "-s", "-k"] if not gitee else ["curl", "-s"]
    if token:
        cmd += ["-H", "Authorization: token %s" % token]
    cmd.append(url)
    try:
        out = subprocess.run(cmd, capture_output=True, text=True, timeout=60).stdout
        return json.loads(out)
    except Exception as e:
        print("  [warn] 请求失败: %s" % e, file=sys.stderr)
        return None


def estimate_verified(assets):
    """返回该 release 里判定为「验证下载」的次数字典 {name: count}。"""
    verified = {}
    jars = [a for a in assets if a["name"].endswith(".jar")]
    srcs = [a for a in assets if a["name"].endswith("-src.zip")]
    counts = {a["name"]: a.get("download_count", 0) for a in assets}
    if jars and srcs:
        j, s = jars[0], srcs[0]
        jc, sc = counts[j["name"]], counts[s["name"]]
        # jar 与 src 下载数相等且都 >=1 -> 一次 GET 验证各拉一次
        if jc >= 1 and jc == sc:
            verified[j["name"]] = 1
            verified[s["name"]] = 1
    elif jars:
        j = jars[0]
        jc = counts[j["name"]]
        # 老版本只有 jar：下载数很小视为验证
        if 0 < jc <= 4:
            verified[j["name"]] = jc
    return verified


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--no-deduct", action="store_true", help="显示原始下载数，不扣减验证下载")
    ap.add_argument("--json", dest="json_out", help="导出统计 JSON 到指定路径")
    ap.add_argument("--gitee-token", dest="gitee_token", help="Gitee access token（查 star）")
    args = ap.parse_args()

    print("=" * 74)
    print("RBMK Monitor · Release 下载统计")
    print("=" * 74)

    # ---------- GitHub ----------
    print("\n【GitHub】%s" % GITHUB_REPO)
    data = curl_json(GH_API)
    if not isinstance(data, list):
        print("  无法获取 release 数据：%s" % (data.get("message") if isinstance(data, dict) else data))
        rows = []
    else:
        rows = []
        for r in data:
            assets = r.get("assets", [])
            raw = sum(a.get("download_count", 0) for a in assets)
            verified = {} if args.no_deduct else estimate_verified(assets)
            vcnt = sum(verified.values())
            real = max(0, raw - vcnt)
            rows.append(OrderedDict([
                ("tag", r.get("tag_name")),
                ("raw", raw),
                ("verified", vcnt),
                ("real", real),
                ("assets", [{"name": a["name"], "download": a.get("download_count", 0),
                             "verified": verified.get(a["name"], 0)} for a in assets]),
            ]))
        rows.sort(key=lambda x: x["raw"], reverse=True)

        print("  %-16s %6s %6s %6s" % ("版本", "原始", "验证", "真实"))
        print("  " + "-" * 36)
        for r in rows[:12]:
            print("  %-16s %6d %6d %6d" % (r["tag"], r["raw"], r["verified"], r["real"]))
        if len(rows) > 12:
            print("  ... 其余 %d 个版本见 JSON 导出" % (len(rows) - 12))
        total_raw = sum(r["raw"] for r in rows)
        total_ver = sum(r["verified"] for r in rows)
        total_real = total_raw - total_ver
        print("  " + "-" * 36)
        print("  %-16s %6d %6d %6d" % ("合计(%d版)" % len(rows), total_raw, total_ver, total_real))
        if not args.no_deduct:
            print("\n  ※ 验证扣减规则：jar 与 src 下载数相等且>=1 -> 各扣1；")
            print("    老版本仅 jar 且下载数<=4 -> 全视为验证。规则可能高估/低估，请结合实际情况判断。")

    # ---------- Gitee ----------
    print("\n【Gitee】%s" % GITEE_REPO)
    gdata = curl_json(GITEE_API, args.gitee_token, gitee=True)
    if isinstance(gdata, list):
        print("  release 数: %d（Gitee API 不提供附件下载计数，无法统计下载量）" % len(gdata))
    else:
        print("  release 数据获取失败（平台限制或需要 token）")
    repo = curl_json(GITEE_REPO_API, args.gitee_token, gitee=True)
    if isinstance(repo, dict):
        print("  star=%s  watch=%s  fork=%s" % (
            repo.get("stargazers_count"), repo.get("watchers_count"), repo.get("forks_count")))

    # ---------- JSON ----------
    if args.json_out:
        payload = {"github": rows, "github_total": {
            "raw": total_raw if data else 0,
            "verified": total_ver if data else 0,
            "real": total_real if data else 0,
        }}
        with open(args.json_out, "w", encoding="utf-8") as f:
            json.dump(payload, f, ensure_ascii=False, indent=2)
        print("\n  JSON 已导出: %s" % args.json_out)


if __name__ == "__main__":
    main()
