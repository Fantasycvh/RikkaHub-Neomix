#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""超长文件盘点（AGENTS.md「重构与架构维护」的机器检查，只读）。

职责：按行数阈值（默认 800）列出源码文件，把每一条标成
  - 待裁决：本轮新增达标、还没有人工裁决
  - 不拆  ：人工已裁决保留（必须写理由 + 日期，见 scripts/longfile_decisions.json）
  - 豁免  ：vendored / 生成物 / 构建产物，不进盘点
并输出可直接贴进台账的 markdown 表。

不做的事：不改任何文件、不给拆分方案。拆分方案属「规划稿」，人工确认后才实施。

用法：
  python scripts/audit_longfile.py                     # 默认仓库根 = 脚本上级目录
  python scripts/audit_longfile.py F:/path/to/repo --format md
  python scripts/audit_longfile.py --threshold 600 --include-tests
  python scripts/audit_longfile.py --fail-on-new       # CI 棘轮：出现未裁决项即 exit 1
  python scripts/audit_longfile.py --write-baseline scripts/longfile_baseline.json
  python scripts/audit_longfile.py --fail-on-new --baseline scripts/longfile_baseline.json
                                                       # 基线棘轮：只卡新增 pending，fail-closed

裁决台账 scripts/longfile_decisions.json：
  {
    "version": 1,
    "exclude": ["material3/material-color-utilities/", "app/src/main/assets/html/"],
    "verdicts": {"app/.../RikkaHubApp.kt": {"verdict": "keep", "reason": "...", "decided": "2026-12-05"}}
  }
  exclude 以 `/` 结尾按目录前缀匹配，否则按精确路径或 glob 匹配。
"""
import fnmatch
import json
import os
import sys

DEFAULT_THRESHOLD = 800
BASELINE_VERSION = 1
DEFAULT_EXTS = (".kt", ".kts", ".java", ".ts", ".tsx", ".js", ".py")
# 构建产物 / 依赖缓存 / 编辑器与工具目录：永远不进盘点
SKIP_DIRS = {
    "build", ".git", ".gradle", ".idea", ".kotlin", "node_modules",
    ".workbuddy", ".cxx", ".externalNativeBuild", "gradle", "dist", "out",
}
# 测试内聚是优点而非问题（台账 §1 口径），默认排除，可用 --include-tests 打开
TEST_MARKERS = ("/src/test/", "/src/androidTest/", "/src/testFixtures/")


class Entry:
    __slots__ = ("lines", "path", "verdict", "reason", "decided", "excluded_by")

    def __init__(self, lines, path):
        self.lines = lines
        self.path = path
        self.verdict = None       # None=pending / "keep" / "split"(已排期, 尚未拆完)
        self.reason = ""
        self.decided = ""
        self.excluded_by = None

    @property
    def pending(self):
        return self.verdict is None


def load_decisions(root):
    path = os.path.join(root, "scripts", "longfile_decisions.json")
    if not os.path.isfile(path):
        return {"version": 1, "exclude": [], "verdicts": {}}
    with open(path, encoding="utf-8") as handle:
        data = json.load(handle)
    data.setdefault("exclude", [])
    data.setdefault("verdicts", {})
    return data


def matches_exclude(rel_path, patterns):
    for pattern in patterns:
        if pattern.endswith("/"):
            if rel_path.startswith(pattern) or ("/" + pattern) in ("/" + rel_path):
                return pattern
        elif fnmatch.fnmatch(rel_path, pattern) or rel_path == pattern:
            return pattern
    return None


def count_lines(path):
    """按 `\\n` 计数（与 `wc -l` 一致；末尾无换行的末行也算一行）。"""
    total = 0
    try:
        with open(path, "rb") as handle:
            while True:
                chunk = handle.read(1 << 20)
                if not chunk:
                    break
                total += chunk.count(b"\n")
        if total == 0:
            return 0
        with open(path, "rb") as handle:
            handle.seek(-1, os.SEEK_END)
            if handle.read(1) != b"\n":
                total += 1
    except OSError:
        return 0
    return total


def scan(root, threshold=DEFAULT_THRESHOLD, exts=DEFAULT_EXTS,
         include_tests=False, decisions=None, collect_excluded=False):
    """返回 (超出阈值的条目, 被排除的条目)。全部路径为仓库相对路径（正斜杠）。"""
    decisions = decisions if decisions is not None else load_decisions(root)
    patterns = decisions.get("exclude", [])
    verdicts = decisions.get("verdicts", {})
    hits, excluded = [], []
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in SKIP_DIRS]
        for name in filenames:
            if not name.endswith(tuple(exts)):
                continue
            abs_path = os.path.join(dirpath, name)
            rel = os.path.relpath(abs_path, root).replace("\\", "/")
            if not include_tests and any(marker in "/" + rel for marker in TEST_MARKERS):
                entry = Entry(0, rel)
                entry.excluded_by = "test"
                if collect_excluded:
                    excluded.append(entry)
                continue
            pattern = matches_exclude(rel, patterns)
            if pattern:
                entry = Entry(0, rel)
                entry.excluded_by = pattern
                if collect_excluded:
                    excluded.append(entry)
                continue
            lines = count_lines(abs_path)
            if lines < threshold:
                continue
            entry = Entry(lines, rel)
            verdict = verdicts.get(rel)
            if verdict:
                entry.verdict = verdict.get("verdict", "keep")
                entry.reason = verdict.get("reason", "")
                entry.decided = verdict.get("decided", "")
            hits.append(entry)
    hits.sort(key=lambda item: (-item.lines, item.path))
    return hits, excluded


def tier_of(lines):
    if lines >= 3000:
        return "P1"
    if lines >= 1500:
        return "P2"
    return "P3"


def render_markdown(hits, threshold, root):
    pending = [h for h in hits if h.pending]
    kept = [h for h in hits if h.verdict and h.verdict != "pending"]
    out = [
        f"# 超长文件盘点（阈值 {threshold} 行）",
        "",
        f"- 命中 {len(hits)} 个文件，其中**待裁决 {len(pending)}**、已裁决 {len(kept)}",
        f"- 根目录：`{os.path.basename(os.path.abspath(root))}`；生成时间由调用方决定，本脚本不写时间戳",
        "",
        "| 行数 | 梯队 | 文件 | 裁决 | 理由 |",
        "|---|---|---|---|---|",
    ]
    for hit in hits:
        verdict = "待裁决" if hit.pending else hit.verdict
        reason = hit.reason or "—"
        out.append(f"| {hit.lines} | {tier_of(hit.lines)} | `{hit.path}` | {verdict} | {reason} |")
    return "\n".join(out)


def render_tsv(hits):
    rows = ["lines\ttier\tpath\tverdict\treason"]
    for hit in hits:
        rows.append(
            f"{hit.lines}\t{tier_of(hit.lines)}\t{hit.path}\t"
            f"{'pending' if hit.pending else hit.verdict}\t{hit.reason or '-'}"
        )
    return "\n".join(rows)


def render_text(hits, threshold):
    out = []
    for hit in hits:
        if hit.pending:
            out.append(f"[待裁决] {hit.lines:5d}  {hit.path}")
        elif hit.verdict == "keep":
            out.append(f"[不拆  ] {hit.lines:5d}  {hit.path}   ({hit.reason})")
        else:
            out.append(f"[{hit.verdict:^6}] {hit.lines:5d}  {hit.path}   ({hit.reason})")
    pending = sum(1 for h in hits if h.pending)
    kept = len(hits) - pending
    out.append("")
    out.append(f"阈值 {threshold}：命中 {len(hits)}（待裁决 {pending} / 已裁决 {kept}）")
    return "\n".join(out)


def build_baseline_payload(hits, threshold):
    """生成棘轮基线 JSON 对象（pending 排序；不读写裁决台账）。"""
    return {
        "version": BASELINE_VERSION,
        "threshold": threshold,
        "pending": sorted(hit.path for hit in hits if hit.pending),
    }


def load_baseline_pending(path, threshold):
    """严格读取基线文件，返回 (pending 集合, 错误说明)；错误说明非 None 即 fail-closed。"""
    if not os.path.isfile(path):
        return None, f"基线文件不存在：{path}"
    try:
        with open(path, encoding="utf-8") as handle:
            data = json.load(handle)
    except (OSError, ValueError) as exc:
        return None, f"基线文件无法解析为 JSON：{path}（{exc}）"
    if not isinstance(data, dict):
        return None, f"基线文件顶层必须是 JSON 对象：{path}"
    version = data.get("version")
    if isinstance(version, bool) or version != BASELINE_VERSION:
        return None, f"基线文件 version 必须为 {BASELINE_VERSION}，实际为 {version!r}"
    pending = data.get("pending")
    if not isinstance(pending, list) or not all(isinstance(item, str) for item in pending):
        return None, "基线文件 pending 必须是字符串数组"
    baseline_threshold = data.get("threshold")
    if isinstance(baseline_threshold, bool) or baseline_threshold != threshold:
        return None, (
            f"基线文件 threshold 与实际生效阈值不一致：基线 {baseline_threshold!r}，当前 {threshold}"
        )
    return set(pending), None


def main(argv):
    # 手写解析：避免为一个只读盘点脚本引入 argparse 的 help/exit 行为差异，
    # 但要正确消费 `--opt value` 的值，别把它当成仓库根路径。
    positional, flags = [], set()
    threshold, fmt = DEFAULT_THRESHOLD, "text"
    baseline_path, write_baseline_path = None, None
    value_opts = {
        "--threshold": "threshold",
        "--format": "format",
        "--baseline": "baseline",
        "--write-baseline": "write_baseline",
    }
    tokens = argv[1:]
    index = 0
    while index < len(tokens):
        token = tokens[index]
        if token.startswith("--"):
            name, has_value, inline = token.partition("=")
            if name in value_opts:
                if has_value:
                    value = inline
                else:
                    index += 1
                    value = tokens[index] if index < len(tokens) else ""
                if not value or value.startswith("--"):
                    print(f"{name} 缺少参数", file=sys.stderr)
                    return 2
                field = value_opts[name]
                if field == "threshold":
                    if not value.isdecimal() or int(value) <= 0:
                        print("--threshold 需要正整数", file=sys.stderr)
                        return 2
                    threshold = int(value)
                elif field == "format":
                    if value not in ("text", "tsv", "md", "json"):
                        print(f"不支持的输出格式 {value}", file=sys.stderr)
                        return 2
                    fmt = value
                elif field == "baseline":
                    baseline_path = value
                else:
                    write_baseline_path = value
            elif token in ("--fail-on-new", "--include-tests"):
                flags.add(token)
            else:
                print(f"无法识别参数 {token}", file=sys.stderr)
                return 2
        else:
            positional.append(token)
        index += 1

    fail_on_new = "--fail-on-new" in flags
    if write_baseline_path is not None and fail_on_new:
        print("--write-baseline 不能与 --fail-on-new 同时使用", file=sys.stderr)
        return 2
    if write_baseline_path is not None and baseline_path is not None:
        print("--write-baseline 不能与 --baseline 同时使用", file=sys.stderr)
        return 2
    if baseline_path is not None and not fail_on_new:
        print("--baseline 必须与 --fail-on-new 同时使用（否则不会生效）", file=sys.stderr)
        return 2

    root = os.path.abspath(
        positional[0] if positional
        else os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    )

    if len(positional) > 1 or not os.path.isdir(root):
        print("请指定一个有效的仓库目录", file=sys.stderr)
        return 2
    if write_baseline_path is not None:
        ledger = os.path.join(root, "scripts", "longfile_decisions.json")
        if (os.path.exists(ledger) and os.path.exists(write_baseline_path)
                and os.path.samefile(ledger, write_baseline_path)):
            print("不能用基线覆盖长文件裁决台账", file=sys.stderr)
            return 2

    decisions = load_decisions(root)
    hits, _ = scan(
        root,
        threshold=threshold,
        include_tests="--include-tests" in flags,
        decisions=decisions,
    )

    if fmt == "md":
        print(render_markdown(hits, threshold, root))
    elif fmt == "tsv":
        print(render_tsv(hits))
    elif fmt == "json":
        payload = [
            {
                "lines": h.lines,
                "tier": tier_of(h.lines),
                "path": h.path,
                "verdict": "pending" if h.pending else h.verdict,
                "reason": h.reason,
                "decided": h.decided,
            }
            for h in hits
        ]
        print(json.dumps({"threshold": threshold, "total": len(hits), "files": payload},
                         ensure_ascii=False, indent=2))
    else:
        print(render_text(hits, threshold))

    pending = [h for h in hits if h.pending]
    print(
        f"LONGFILE threshold={threshold} hit={len(hits)} pending={len(pending)} "
        f"kept={len(hits) - len(pending)}",
        file=sys.stderr,
    )
    if write_baseline_path is not None:
        baseline_payload = build_baseline_payload(hits, threshold)
        try:
            with open(write_baseline_path, "w", encoding="utf-8") as handle:
                handle.write(json.dumps(baseline_payload, ensure_ascii=False, indent=2) + "\n")
        except OSError as exc:
            print(f"无法写入基线文件：{write_baseline_path}（{exc}）", file=sys.stderr)
            return 1
        print(
            f"已写入 longfile 基线：{write_baseline_path}（pending={len(baseline_payload['pending'])}）",
            file=sys.stderr,
        )
        return 0
    if fail_on_new:
        if baseline_path is not None:
            baseline_pending, error = load_baseline_pending(baseline_path, threshold)
            if error is not None:
                print(f"longfile 基线校验失败：{error}", file=sys.stderr)
                return 1
            added = sorted({h.path for h in pending} - baseline_pending)
            if added:
                print("出现新增未裁决的超长文件（相对基线）：", file=sys.stderr)
                for path in added:
                    print(f"  + {path}", file=sys.stderr)
                return 1
            return 0
        if pending:
            print("出现未裁决的超长文件：先人工裁决（拆/不拆 + 理由）再改台账。", file=sys.stderr)
            return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
