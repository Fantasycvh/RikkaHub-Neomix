#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""仓库入口文档、docs/ 与仓库现状的一致性核查（AGENTS.md「重构与架构维护」周度体检的机器检查，只读）。

三类可机械判定的失真，其余（结论是否被代码推翻）留给人工：

  L  相对链接失效：`[x](y)` / `![x](y)` 指向的本地文件不存在
  P  路径引用失效：反引号里的**完整仓库相对路径**（app/… 、scripts/… 等）不存在
     ——需人工判读：可能是他仓引用、计划中的新文件，或真的移位/删除
  N  行号越界：`Foo.kt:1234` 超过文件实际行数（重构后行号漂移的典型残留）

刻意不做的事（否则噪声淹没信号）：
  - 不校验 `data/ai/…`、`/profile.md`、`A/data/…` 这类缩写或 git --stat 截断串
  - 不校验 `.tmp/`、`原型/`、`changelog/` 等非当前工作树路径（`changelog/` 已于 2026-12-05 移除，
    内容在 git 历史；见 scripts/docs_status_ignore.json）
  - 不判断「这篇结论是否已被代码推翻」——那是人看状态行的事

用法：
  python scripts/audit_docs_status.py [repo-root] [--format text|md|json] [--strict]

`--strict`：出现 L 或 N 类即 exit 1（AGENTS 契约要求 L、N 为 0）；P 仅报告供人工 triage。
默认永远 exit 0，只做周报。
"""
import fnmatch
import json
import os
import re
import sys
import urllib.parse

DOCS_DIR = "docs"
TOP_DIRS = (
    "app", "ai", "common", "document", "material3", "search", "speech", "web",
    "workspace", "terminal", "mediagen", "oauth", "gradle", "scripts",
    "build-logic", "web-ui", "bettertext-text", "bettertext-markdown",
    "plugin-api", "plugin-manager", "docs",
)
CODE_EXTS = (".kt", ".kts", ".java", ".py", ".ts", ".tsx", ".js", ".json",
             ".xml", ".yml", ".yaml", ".gradle", ".toml", ".md", ".sh")

LINK_RE = re.compile(r"!?\[[^\]]*\]\(([^)\s]+)(?:\s+\"[^\"]*\")?\)")
# A missing closing parenthesis otherwise silently drops a moved Markdown link from LINK_RE.
UNCLOSED_MD_RE = re.compile(r'!?\[[^\]\n]*\]\(((?!https?://)[^\s()]+\.md)(?=\s|$)(?!\s*(?:"[^"]*")?\s*\))')
CODE_SPAN_RE = re.compile(r"`([^`\n]+)`")
FENCE_RE = re.compile(r"```.*?```", re.S)
PATH_RE = re.compile(
    r"^(?:" + "|".join(TOP_DIRS) + r")/[\w./\-\u4e00-\u9fa5]+?\.(?:" +
    "|".join(ext.lstrip(".") for ext in CODE_EXTS) + r")$"
)
# 只校验「无歧义的仓库相对路径」：必须带 /src/ 或明确落在工具/文档目录。
# 模块内缩写（`ai/core/Usage.kt`）与 git --stat 截断串（`app/.../Foo.kt`）一律跳过。
UNAMBIGUOUS_MARKERS = ("/src/", "docs/", "scripts/", "gradle/", "web-ui/", "build-logic/")
LINE_TAIL_RE = re.compile(r":(\d+)(?:-(\d+))?$")


class Finding:
    __slots__ = ("kind", "doc", "ref", "detail")

    def __init__(self, kind, doc, ref, detail=""):
        self.kind = kind
        self.doc = doc
        self.ref = ref
        self.detail = detail


def load_ignore(root):
    path = os.path.join(root, "scripts", "docs_status_ignore.json")
    if not os.path.isfile(path):
        return {"prefixes": [], "patterns": [], "path_check_doc_ignore": []}
    with open(path, encoding="utf-8") as handle:
        data = json.load(handle)
    data.setdefault("prefixes", [])
    data.setdefault("patterns", [])
    data.setdefault("path_check_doc_ignore", [])
    return data


def ignored(ref, rules):
    # `../changelog/x.md` 与 `changelog/x.md` 指向同一个「按设计不存在」的目录，都要忽略
    normalized = ref
    while normalized.startswith(("./", "../")):
        normalized = normalized[3:] if normalized.startswith("../") else normalized[2:]
    for prefix in rules.get("prefixes", []):
        if ref == prefix or ref.startswith(prefix):
            return True
        if normalized == prefix or normalized.startswith(prefix):
            return True
    for pattern in rules.get("patterns", []):
        if fnmatch.fnmatch(ref, pattern) or fnmatch.fnmatch(normalized, pattern):
            return True
    return False


def strip_code(text):
    """去掉围栏代码块与行内代码，避免把示例文本当成真链接。"""
    text = FENCE_RE.sub(lambda m: "\n" * m.group(0).count("\n"), text)
    return CODE_SPAN_RE.sub("", text)


def line_count(path):
    with open(path, "rb") as handle:
        return sum(1 for _ in handle)


def check_doc(root, doc_path, rules, findings):
    base = os.path.dirname(doc_path)
    raw = open(doc_path, encoding="utf-8", errors="ignore").read()
    rel_doc = os.path.relpath(doc_path, root).replace("\\", "/")
    skip_paths = any(
        fnmatch.fnmatch(rel_doc, pattern)
        for pattern in rules.get("path_check_doc_ignore", [])
    )

    prose = strip_code(raw)
    for match in UNCLOSED_MD_RE.finditer(prose):
        findings.append(Finding("L", rel_doc, match.group(1), "Markdown 链接缺少右括号"))
    for match in LINK_RE.finditer(prose):
        target = match.group(1)
        if target.startswith(("http://", "https://", "mailto:", "#")) or "<" in target:
            continue
        bare = urllib.parse.unquote(target.split("#")[0])
        if not bare or ignored(bare, rules):
            continue
        if bare.startswith("file:///"):
            findings.append(Finding("L", rel_doc, target,
                                    "绝对 file:/// 链接，换机器即失效"))
            continue
        resolved = os.path.normpath(os.path.join(base, bare))
        if not os.path.exists(resolved):
            findings.append(Finding("L", rel_doc, target, ""))

    for match in CODE_SPAN_RE.finditer(raw):
        if skip_paths:
            break
        token = match.group(1).strip()
        line_no = None
        tail = LINE_TAIL_RE.search(token)
        if tail:
            line_no = max(int(tail.group(1)), int(tail.group(2) or 0))
            token = token[: tail.start()]
        if not PATH_RE.match(token) or ignored(token, rules):
            continue
        if "..." in token or not any(marker in token for marker in UNAMBIGUOUS_MARKERS):
            continue
        line_start = raw.rfind("\n", 0, match.start()) + 1
        line_end = raw.find("\n", match.end())
        line_text = raw[line_start: line_end if line_end != -1 else len(raw)]
        # 计划中的新文件（表格里标「新」/ 明确写「计划」「待建」）不算失真；
        # 已删除但保留为历史证据的引用，同行写「已移除/已于/已删」即视为已标注。
        if any(marker in line_text for marker in
               ("（新）", "（计划", "（待建", "已移除", "已于", "已删", "已下线")):
            continue
        target = os.path.join(root, token.replace("/", os.sep))
        if not os.path.exists(target):
            findings.append(Finding("P", rel_doc, token, "路径不存在（可能已移动/删除）"))
            continue
        if line_no is not None and target.endswith(CODE_EXTS):
            total = line_count(target)
            if line_no > total:
                findings.append(Finding("N", rel_doc, match.group(1).strip(),
                                        f"文件实际 {total} 行"))


def scan(root, rules=None):
    root = os.path.abspath(root)
    rules = rules or load_ignore(root)
    findings = []
    for name in ("AGENTS.md", "README.md", "CONTRIBUTING.md", ".github/pull_request_template.md"):
        guide = os.path.join(root, name)
        if os.path.isfile(guide):
            check_doc(root, guide, rules, findings)
    docs_root = os.path.join(root, DOCS_DIR)
    for dirpath, _dirnames, filenames in os.walk(docs_root):
        for name in filenames:
            if name.endswith(".md"):
                check_doc(root, os.path.join(dirpath, name), rules, findings)
    order = {"L": 0, "P": 1, "N": 2}
    findings.sort(key=lambda f: (order[f.kind], f.doc, f.ref))
    return findings


def render(findings, root, fmt="text"):
    counts = {kind: sum(1 for f in findings if f.kind == kind) for kind in ("L", "P", "N")}
    if fmt == "json":
        return json.dumps(
            {"summary": counts,
             "findings": [{"kind": f.kind, "doc": f.doc, "ref": f.ref, "detail": f.detail}
                          for f in findings]},
            ensure_ascii=False, indent=2,
        )
    if fmt == "md":
        out = ["| 类 | 文档 | 引用 | 说明 |", "|---|---|---|---|"]
        for f in findings:
            out.append(f"| {f.kind} | `{f.doc}` | `{f.ref}` | {f.detail or '—'} |")
        out.append("")
        out.append(f"L={counts['L']} P={counts['P']} N={counts['N']}")
        return "\n".join(out)
    labels = {"L": "相对链接失效", "P": "路径引用失效", "N": "行号越界"}
    out = []
    for kind in ("L", "P", "N"):
        group = [f for f in findings if f.kind == kind]
        if not group:
            continue
        out.append(f"[{kind}] {labels[kind]}（{len(group)}）")
        for f in group:
            suffix = f"  ({f.detail})" if f.detail else ""
            out.append(f"  {f.doc}  ->  {f.ref}{suffix}")
    out.append("")
    out.append(f"L={counts['L']}  P={counts['P']}  N={counts['N']}")
    return "\n".join(out)


def main(argv):
    positional, flags, fmt = [], set(), "text"
    tokens = argv[1:]
    index = 0
    while index < len(tokens):
        token = tokens[index]
        if token.startswith("--"):
            name, has_value, inline = token.partition("=")
            if name == "--format":
                if has_value:
                    fmt = inline
                else:
                    index += 1
                    fmt = tokens[index] if index < len(tokens) else ""
                if fmt not in ("text", "md", "json"):
                    print("--format 需要 text、md 或 json", file=sys.stderr)
                    return 2
            elif token == "--strict":
                flags.add(token)
            else:
                print(f"无法识别参数 {token}", file=sys.stderr)
                return 2
        else:
            positional.append(token)
        index += 1
    root = os.path.abspath(
        positional[0] if positional
        else os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    )
    if len(positional) > 1 or not os.path.isdir(root):
        print("请指定一个有效的仓库目录", file=sys.stderr)
        return 2
    findings = scan(root)
    print(render(findings, root, fmt))
    counts = {kind: sum(1 for f in findings if f.kind == kind) for kind in ("L", "P", "N")}
    print(f"DOCS L={counts['L']} P={counts['P']} N={counts['N']}", file=sys.stderr)
    if "--strict" in flags and (counts["L"] or counts["N"]):
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
