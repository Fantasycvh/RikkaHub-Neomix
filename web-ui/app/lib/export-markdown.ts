import type { ConversationDto, MessageDto, UIMessagePart } from "~/types";

function markdownCodeFence(content: string, language = ""): string {
  let longest = 2;
  for (const match of content.matchAll(/`{3,}/g)) {
    longest = Math.max(longest, match[0].length);
  }
  const fence = "`".repeat(longest + 1);
  const suffix = content.endsWith("\n") ? "" : "\n";
  return `${fence}${language}\n${content}${suffix}${fence}`;
}

function formatToolInputJson(raw: string): string {
  try {
    return JSON.stringify(JSON.parse(raw), null, 2);
  } catch {
    return raw;
  }
}

// Match ExportMarkdownBoundary.kt. Keep an unfinished block in its original
// part so a reader cannot absorb subsequent messages into it.
function boundExportMarkdown(raw: string, quoted = false): string {
  const lines = raw.replace(/\r\n?/g, "\n").split("\n");
  let fence = "";
  let math = false;
  const containers: string[] = [];
  const tokens = /(?<!`)(`+)(?!`).*?(?<!`)\1(?!`)|<!--|<!\[CDATA\[|<\?|<\/?(?:script|style|textarea|title|xmp|plaintext|iframe|noscript|template|redacted|details|pre|i|s|del|strike)\b/gi;
  for (const [index, line] of lines.entries()) {
    const match = /^ {0,3}(`{3,}|~{3,})(.*)$/.exec(line);
    const marker = match?.[1];
    const info = match?.[2] ?? "";
    if (fence) {
      if (marker?.startsWith(fence) && !info.trim()) fence = "";
      continue;
    }
    if (marker && (marker[0] !== "`" || !info.includes("`"))) {
      fence = marker;
      continue;
    }
    if (/^(    |\t)/.test(line)) continue;
    const trimmed = line.trim();
    if (math && trimmed.endsWith("$$")) math = false;
    else if (trimmed.startsWith("$$") && !trimmed.includes("$$", 2)) math = true;
    if (!line.includes("<")) continue;
    lines[index] = line.replace(tokens, (value) => {
      if (value.startsWith("`")) return value;
      const name = value.replace(/^<\/?/, "").toLowerCase();
      if (quoted) return "&lt;" + value.slice(1);
      if (["i", "s", "del", "strike"].includes(name)) return value;
      if (name !== "details" && name !== "pre") return "&lt;" + value.slice(1);
      if (value.startsWith("</")) {
        const pos = containers.lastIndexOf(name);
        if (pos >= 0) containers.splice(pos, 1);
      } else {
        containers.push(name);
      }
      return value;
    });
  }
  if (fence) {
    if (lines.at(-1) === "") lines.pop();
    lines.push(fence);
  }
  if (math) lines.push("$$");
  for (const name of containers.reverse()) lines.push("", `</${name}>`);
  return lines.join("\n");
}

function exportLabel(text: string): string {
  return text.replace(/[\r\n]/g, " ").replaceAll("<", "&lt;");
}

function appendAttachmentOrNoticePart(
  lines: string[],
  part: UIMessagePart,
  includeReasoning: boolean,
  inToolOutput: boolean,
): boolean {
  if (part.type === "reasoning" && includeReasoning && part.reasoning.trim()) {
    if (!inToolOutput) {
      lines.push("> **Thinking:**");
    }
    for (const line of boundExportMarkdown(part.reasoning, true).split("\n")) {
      lines.push(`> ${line}`);
    }
    if (!inToolOutput) lines.push("");
    return true;
  }
  if (part.type === "image" && part.url) {
    lines.push(`![${inToolOutput ? "Tool Image" : "image"}](${part.url})`);
    if (!inToolOutput) lines.push("");
    return true;
  }
  if (part.type === "document" && (part.fileName || part.url)) {
    if (part.url) {
      lines.push(`[${exportLabel(part.fileName || part.url)}](${part.url})`);
    } else {
      lines.push(`[Document: ${exportLabel(part.fileName)}]`);
    }
    if (!inToolOutput) lines.push("");
    return true;
  }
  if (part.type === "video" && part.url) {
    lines.push(`[Video](${part.url})`);
    if (!inToolOutput) lines.push("");
    return true;
  }
  if (part.type === "audio" && part.url) {
    lines.push(`[Audio](${part.url})`);
    if (!inToolOutput) lines.push("");
    return true;
  }
  if (part.type === "notice" && part.text.trim()) {
    // Match Android: preserve literal output when Markdown quoting would change it.
    const noticeLines = part.text.split(/\r\n?|\n/);
    if (noticeLines.some((line) => !line || line !== line.trim() || /[`*_\[\]~|&\\$=]/.test(line))) {
      lines.push(markdownCodeFence(part.text, "text"));
    } else {
      for (const line of noticeLines) lines.push(`> *${exportLabel(line)}*`);
    }
    if (!inToolOutput) lines.push("");
    return true;
  }
  return false;
}

function appendMessageParts(
  lines: string[],
  parts: UIMessagePart[],
  includeReasoning: boolean,
) {
  for (const part of parts) {
    if (part.type === "text" && part.text.trim()) {
      lines.push(boundExportMarkdown(part.text));
      lines.push("");
    } else if (appendAttachmentOrNoticePart(lines, part, includeReasoning, false)) {
      continue;
    } else if (part.type === "tool" || part.type === "server_tool") {
      lines.push(`**Tool**: \`${part.toolName}\``);
      if (part.toolCallId) {
        lines.push(`- Call ID: \`${part.toolCallId}\``);
      }
      if (part.type === "server_tool") {
        if (part.input != null) {
          lines.push("Input:", markdownCodeFence(JSON.stringify(part.input, null, 2), "json"));
        }
        if (part.output != null) {
          lines.push("Output:", markdownCodeFence(JSON.stringify(part.output, null, 2), "json"));
        }
        lines.push("");
        continue;
      }
      lines.push("Input:");
      lines.push(markdownCodeFence(formatToolInputJson(part.input), "json"));
      if (part.output && part.output.length > 0) {
        lines.push("Output:");
        for (const out of part.output) {
          if (out.type === "text") {
            lines.push(markdownCodeFence(out.text, "text"));
          } else {
            appendAttachmentOrNoticePart(lines, out, includeReasoning, true);
          }
        }
      }
      lines.push("");
    }
  }
}

export function convertMessageToMarkdown(
  message: MessageDto,
  includeReasoning: boolean,
): string {
  const lines: string[] = [];
  appendMessageParts(lines, message.parts, includeReasoning);
  return lines.join("\n").trimEnd();
}

export function convertConversationToMarkdown(
  detail: ConversationDto,
  includeReasoning: boolean,
): string {
  const lines: string[] = [];

  if (detail.title) {
    lines.push(`# ${exportLabel(detail.title)}`);
    lines.push("");
  }

  for (const node of detail.messages) {
    const message = node.messages[node.selectIndex] ?? node.messages[0];
    if (!message) continue;

    const isNotice =
      message.annotations?.some((a) => a.type === "external_notice" || a.type === "subagent_notice") ||
      (message.parts.some((part) => part.type === "notice") &&
        message.parts.every((part) => part.type === "notice" || (part.type === "text" && !part.text.trim())));
    const roleLabel = isNotice
      ? "## SYSTEM"
      : message.role === "USER"
        ? "## User"
        : message.role === "ASSISTANT"
          ? "## Assistant"
          : `## ${message.role}`;

    lines.push(roleLabel);
    lines.push("");
    appendMessageParts(lines, message.parts, includeReasoning);
  }

  return lines.join("\n").trimEnd();
}

const DEFAULT_EXPORT_TITLE = "conversation";
const MAX_EXPORT_TITLE_CODE_POINTS = 60;
const MAX_EXPORT_TITLE_UTF8_BYTES = 120;
const ILLEGAL_FILENAME_CHARS = new Set(["/", "\\", ":", "*", "?", '"', "<", ">", "|"]);
const WINDOWS_RESERVED_NAMES = new Set([
  "CON",
  "PRN",
  "AUX",
  "NUL",
  "COM1",
  "COM2",
  "COM3",
  "COM4",
  "COM5",
  "COM6",
  "COM7",
  "COM8",
  "COM9",
  "LPT1",
  "LPT2",
  "LPT3",
  "LPT4",
  "LPT5",
  "LPT6",
  "LPT7",
  "LPT8",
  "LPT9",
]);

function utf8ByteLength(codePoint: number): number {
  if (codePoint <= 0x7f) return 1;
  if (codePoint <= 0x7ff) return 2;
  if (codePoint <= 0xffff) return 3;
  return 4;
}

function isTrimChar(ch: string): boolean {
  return ch === "." || ch === "_" || /\s/.test(ch);
}

function trimEdgeChars(text: string): string {
  const chars = Array.from(text);
  let start = 0;
  let end = chars.length;
  while (start < end && isTrimChar(chars[start])) start += 1;
  while (end > start && isTrimChar(chars[end - 1])) end -= 1;
  return chars.slice(start, end).join("");
}

function truncateByCodePointsAndUtf8Bytes(
  text: string,
  maxCodePoints: number,
  maxUtf8Bytes: number,
): string {
  let result = "";
  let codePoints = 0;
  let utf8Bytes = 0;
  for (const ch of text) {
    if (codePoints >= maxCodePoints) break;
    const cp = ch.codePointAt(0)!;
    const bytes = utf8ByteLength(cp);
    if (utf8Bytes + bytes > maxUtf8Bytes) break;
    result += ch;
    codePoints += 1;
    utf8Bytes += bytes;
  }
  return result;
}

export function sanitizeExportFileName(
  title: string | null | undefined,
  fallback = DEFAULT_EXPORT_TITLE,
): string {
  if (!title || !title.trim()) return fallback;

  let cleaned = "";
  let lastWasSpace = false;
  let lastWasUnderscore = false;

  for (const ch of title) {
    const cp = ch.codePointAt(0)!;
    const isDisallowedControl =
      cp < 0x20 ||
      cp === 0x7f ||
      (cp >= 0x80 && cp <= 0x9f) ||
      cp === 0x2028 ||
      cp === 0x2029;
    const isIllegal = ILLEGAL_FILENAME_CHARS.has(ch);

    if (isDisallowedControl || isIllegal) {
      if (!lastWasUnderscore) {
        cleaned += "_";
        lastWasUnderscore = true;
        lastWasSpace = false;
      }
    } else if (/\s/.test(ch)) {
      if (!lastWasSpace) {
        cleaned += " ";
        lastWasSpace = true;
        lastWasUnderscore = false;
      }
    } else if (ch === "_") {
      if (!lastWasUnderscore) {
        cleaned += "_";
        lastWasUnderscore = true;
        lastWasSpace = false;
      }
    } else {
      cleaned += ch;
      lastWasSpace = false;
      lastWasUnderscore = false;
    }
  }

  const trimmed = trimEdgeChars(cleaned);
  if (!trimmed) return fallback;

  let truncated = truncateByCodePointsAndUtf8Bytes(
    trimmed,
    MAX_EXPORT_TITLE_CODE_POINTS,
    MAX_EXPORT_TITLE_UTF8_BYTES,
  );
  const chars = Array.from(truncated);
  let end = chars.length;
  while (end > 0 && isTrimChar(chars[end - 1])) end -= 1;
  truncated = chars.slice(0, end).join("");
  if (!truncated) return fallback;

  if (WINDOWS_RESERVED_NAMES.has(truncated.toUpperCase())) {
    return `${truncated}_chat`;
  }
  return truncated;
}

export function formatExportTimestamp(now = new Date()): string {
  const pad = (value: number) => String(value).padStart(2, "0");
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}_${pad(now.getHours())}-${pad(now.getMinutes())}-${pad(now.getSeconds())}`;
}

export function buildConversationExportFileName(
  title: string | null | undefined,
  extension = "md",
  now = new Date(),
): string {
  const ext = extension.replace(/^\.+/, "");
  return `${sanitizeExportFileName(title)}_${formatExportTimestamp(now)}.${ext}`;
}

export function downloadMarkdown(content: string, filename: string) {
  const blob = new Blob([content], { type: "text/markdown;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  document.body.removeChild(a);
  URL.revokeObjectURL(url);
}
