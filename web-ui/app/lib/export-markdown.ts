import type { ConversationDto, MessageDto } from "~/types";

export function convertMessageToMarkdown(
  message: MessageDto,
  includeReasoning: boolean,
): string {
  const lines: string[] = [];

  for (const part of message.parts) {
    if (part.type === "text" && part.text.trim()) {
      lines.push(part.text.trim());
      lines.push("");
    } else if (part.type === "reasoning" && includeReasoning && part.reasoning.trim()) {
      lines.push("> **Thinking:**");
      for (const line of part.reasoning.trim().split("\n")) {
        lines.push(`> ${line}`);
      }
      lines.push("");
    } else if (part.type === "image" && part.url) {
      lines.push(`![image](${part.url})`);
      lines.push("");
    } else if (part.type === "document" && part.fileName) {
      lines.push(`[${part.fileName}](${part.url})`);
      lines.push("");
    }
  }

  return lines.join("\n").trim();
}

export function convertConversationToMarkdown(
  detail: ConversationDto,
  includeReasoning: boolean,
): string {
  const lines: string[] = [];

  if (detail.title) {
    lines.push(`# ${detail.title}`);
    lines.push("");
  }

  for (const node of detail.messages) {
    const message = node.messages[node.selectIndex] ?? node.messages[0];
    if (!message) continue;

    const roleLabel =
      message.role === "USER"
        ? "## User"
        : message.role === "ASSISTANT"
          ? "## Assistant"
          : `## ${message.role}`;

    lines.push(roleLabel);
    lines.push("");

    for (const part of message.parts) {
      if (part.type === "text" && part.text.trim()) {
        lines.push(part.text.trim());
        lines.push("");
      } else if (part.type === "reasoning" && includeReasoning && part.reasoning.trim()) {
        lines.push("> **Thinking:**");
        for (const line of part.reasoning.trim().split("\n")) {
          lines.push(`> ${line}`);
        }
        lines.push("");
      } else if (part.type === "image" && part.url) {
        lines.push(`![image](${part.url})`);
        lines.push("");
      } else if (part.type === "document" && part.fileName) {
        lines.push(`[${part.fileName}](${part.url})`);
        lines.push("");
      }
    }
  }

  return lines.join("\n").trim();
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
