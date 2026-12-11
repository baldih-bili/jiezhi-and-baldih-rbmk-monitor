#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""用 HEAD 请求验证 release 直链可用性（不计入下载量）。

替代旧的 curl -L -o /dev/null 验证方式（GET 会被 GitHub 计入 download_count，
污染下载统计）。HEAD 只取响应头，不传输文件内容，不会增加计数。

用法：
  python tools/verify_release.py 18.8.7
  python tools/verify_release.py 18.8.7 --gitee   # 同时验证 Gitee
  python tools/verify_release.py 18.8.7 --expect-size 1803904   # 校验 jar 大小

退出码：0 = 全部通过，1 = 有失败。
"""
import argparse
import subprocess
import sys

GH_BASE = "https://github.com/baldih-bili/jiezhi-and-baldih-rbmk-monitor/releases/download"
GT_BASE = "https://gitee.com/baldih/jiezhi-and-baldih-rbmk-monitor/releases/download"


def head(url, token=None):
    """返回 (http_code, content_length, ok)。用 HEAD，不传输内容、不计下载量。"""
    cmd = ["curl", "-s", "-k", "-I", "-L", "-w", "\n%{http_code}\n", url]
    if token:
        cmd[1:1] = ["-H", "Authorization: token %s" % token]
    out = subprocess.run(cmd, capture_output=True, text=True, timeout=60).stdout
    lines = out.strip().splitlines()
    code = lines[-1].strip() if lines else "000"
    size = None
    for line in lines:
        if line.lower().startswith("content-length:"):
            try:
                size = int(line.split(":", 1)[1].strip())
            except ValueError:
                pass
    return code, size, code.startswith("2")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("tag", help="release 标签，如 18.8.7")
    ap.add_argument("--gitee", action="store_true", help="同时验证 Gitee 直链")
    ap.add_argument("--jar", default=None, help="jar 文件名（默认 RBMK-Monitor-<tag>.jar）")
    ap.add_argument("--src", default=None, help="源码包名（默认 RBMK-Monitor-<tag>-src.zip）")
    ap.add_argument("--expect-size", type=int, default=None, help="jar 期望字节数（可选）")
    args = ap.parse_args()

    jar = args.jar or "RBMK-Monitor-%s.jar" % args.tag
    src = args.src or "RBMK-Monitor-%s-src.zip" % args.tag
    ok_all = True

    def check(label, url, expect=None):
        nonlocal ok_all
        print("  [%s] %s" % (label, url))
        code, size, ok = head(url)
        size_s = str(size) if size is not None else "?"
        if not ok:
            print("     FAIL http=%s size=%s" % (code, size_s))
            ok_all = False
        elif expect is not None and size != expect:
            print("     WARN http=%s size=%s (期望 %d)" % (code, size_s, expect))
            ok_all = False
        else:
            print("     OK   http=%s size=%s" % (code, size_s))

    print("=== GitHub 直链（HEAD，不计下载量）tag=%s ===" % args.tag)
    check("jar", "%s/%s/%s" % (GH_BASE, args.tag, jar), args.expect_size)
    check("src", "%s/%s/%s" % (GH_BASE, args.tag, src))

    if args.gitee:
        print("\n=== Gitee 直链（HEAD，不计下载量）tag=%s ===" % args.tag)
        check("jar", "%s/%s/%s" % (GT_BASE, args.tag, jar), args.expect_size)
        check("src", "%s/%s/%s" % (GT_BASE, args.tag, src))

    print("\n结果: %s" % ("全部通过" if ok_all else "存在失败"))
    sys.exit(0 if ok_all else 1)


if __name__ == "__main__":
    main()
