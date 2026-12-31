/**
 * 会话导出文件名清洗与拼接测试（node + tsx）。
 *
 * 运行：`pnpm run test:web-export`（等价 `tsx app/lib/export-markdown.test.mts`）
 */

let failed = 0;
function check(label: string, actual: unknown, expected: unknown) {
  const ok = Object.is(actual, expected);
  if (!ok) failed++;
  console.log(`${ok ? "PASS" : "FAIL"}  ${label}`);
  if (!ok) {
    console.log("   expected:", JSON.stringify(expected));
    console.log("   actual  :", JSON.stringify(actual));
  }
}

const {
  buildConversationExportFileName,
  convertConversationToMarkdown,
  convertMessageToMarkdown,
  formatExportTimestamp,
  sanitizeExportFileName,
} = await import("./export-markdown");
import type { ConversationDto, MessageDto } from "~/types";

const fixedNow = new Date(2026, 11, 25, 10, 30, 5);
const utf8Len = (s: string) => new TextEncoder().encode(s).length;

check("普通中文标题", sanitizeExportFileName("项目需求讨论"), "项目需求讨论");
check("空白标题回退", sanitizeExportFileName("   "), "conversation");
check("null 标题回退", sanitizeExportFileName(null), "conversation");
check("非法字符清洗并折叠", sanitizeExportFileName('a/b\\c:*?"<>|d'), "a_b_c_d");
check("全非法字符回退", sanitizeExportFileName('///:***?'), "conversation");
check("首尾点号与下划线裁剪", sanitizeExportFileName("..hidden.."), "hidden");
check("单双点路径回退", sanitizeExportFileName(".."), "conversation");
check("控制字符与行分隔符过滤", sanitizeExportFileName("line1\r\n\t\u007f\u2028\u2029line2"), "line1_line2");
check("Windows 保留名规避 (CON)", sanitizeExportFileName("CON"), "CON_chat");
check("Windows 保留名规避 (nul)", sanitizeExportFileName("nul"), "nul_chat");
check("Windows 保留名规避 (lpt9)", sanitizeExportFileName("lpt9"), "lpt9_chat");

const longChinese = "你".repeat(60);
const truncatedChinese = sanitizeExportFileName(longChinese);
check("长中文按 120 UTF-8 字节截断", utf8Len(truncatedChinese), 120);
check("长中文截断后为 40 字", Array.from(truncatedChinese).length, 40);

const longEmoji = "😀".repeat(40);
const truncatedEmoji = sanitizeExportFileName(longEmoji);
check("长 emoji 不劈裂代理对", utf8Len(truncatedEmoji), 120);
check("长 emoji 截断后为 30 个", Array.from(truncatedEmoji).length, 30);

const longAscii = "a".repeat(80);
check("长 ASCII 按 60 字符截断", sanitizeExportFileName(longAscii).length, 60);

check("时间戳格式", formatExportTimestamp(fixedNow), "2026-12-25_10-30-05");
check(
  "完整会话导出文件名",
  buildConversationExportFileName("项目:规划/v1", "md", fixedNow),
  "项目_规划_v1_2026-12-25_10-30-05.md",
);
check(
  "空标题完整文件名",
  buildConversationExportFileName("", ".md", fixedNow),
  "conversation_2026-12-25_10-30-05.md",
);

const sampleMessage: MessageDto = {
  id: "m1",
  role: "ASSISTANT",
  createdAt: "2026-12-27T13:30:00Z",
  parts: [
    { type: "reasoning", reasoning: "step1\r\nstep2" },
    { type: "notice", eventId: "evt1", text: "System notice" },
    {
      type: "tool",
      toolCallId: "call_9",
      toolName: "run_cmd",
      input: '{"cmd":"ls"}',
      approvalState: { type: "auto" },
      output: [
        { type: "text", text: "before\n```ts\nconst x = 1;\n```\nafter" },
        { type: "image", url: "/files/tool.png" },
      ],
    },
    {
      type: "server_tool",
      toolCallId: "search1",
      toolName: "web_search",
      input: { query: "query" },
      output: { result: "output ```" },
    },
    { type: "video", url: "/files/clip.mp4" },
    { type: "audio", url: "/files/voice.m4a" },
    { type: "document", url: "", fileName: "notes.pdf", mime: "application/pdf" },
    { type: "document", url: "/files/spec.md", fileName: "spec.md", mime: "text/markdown" },
    { type: "text", text: "Final reply" },
  ],
};

const msgMd = convertMessageToMarkdown(sampleMessage, true);
check("单消息导出包含 CRLF 拆分思考", msgMd.includes("> step1\n> step2"), true);
check("单消息导出包含 notice", msgMd.includes("> *System notice*"), true);
check("单消息导出包含 tool 动态围栏", msgMd.includes("````text\nbefore\n```ts\nconst x = 1;\n```\nafter\n````"), true);
check("单消息导出包含 video", msgMd.includes("[Video](/files/clip.mp4)"), true);
check("单消息导出包含 audio", msgMd.includes("[Audio](/files/voice.m4a)"), true);
check("单消息导出包含无 URL 文档占位", msgMd.includes("[Document: notes.pdf]"), true);
check("单消息导出包含有 URL 文档链接", msgMd.includes("[spec.md](/files/spec.md)"), true);

check("服务端工具含输入与结果", msgMd.includes("`web_search`") && msgMd.includes('"query": "query"') && msgMd.includes('"result": "output ```"'), true);

const convDto: ConversationDto = {
  id: "c1",
  assistantId: "a1",
  title: "Full Parts Chat",
  messages: [{ id: "n1", selectIndex: 0, messages: [sampleMessage] }],
  chatSuggestions: [],
  isPinned: false,
  createAt: 1,
  updateAt: 2,
  isGenerating: false,
};
const convMd = convertConversationToMarkdown(convDto, false);
check("会话导出隐藏思考时不输出 Thinking", convMd.includes("> **Thinking:**"), false);
check("会话导出包含 tool 与正文", convMd.includes("**Tool**: `run_cmd`") && convMd.includes("Final reply"), true);

const boundaryMessage: MessageDto = {
  ...sampleMessage,
  parts: [
    { type: "reasoning", reasoning: "literal <i> <s> <script> <style>" },
    { type: "text", text: "`<script>`\n\n````html\r\n<style>\n```" },
    { type: "notice", text: "    <script>", eventId: "n1" },
    { type: "text", text: "<!-- interrupted\n<details><summary>More</summary>" },
    { type: "text", text: "~~~~js\nx()" },
    { type: "text", text: "$$\nx+y" },
    { type: "text", text: "**TAIL_TEST**" },
  ],
};
const boundary = convertMessageToMarkdown(boundaryMessage, true);
check("缩进通知保留在纯文本围栏内", boundary.includes("```text\n    <script>\n```\n"), true);
const output = "external task result\n    value = **literal**\n\n```\n<status> & done";
const noticeOnly: MessageDto = {
  ...sampleMessage,
  role: "USER",
  parts: [{ type: "text", text: " " }, { type: "notice", eventId: "event", text: output }],
};
const noticeMd = convertConversationToMarkdown({
  ...convDto,
  messages: [{ id: "notice", selectIndex: 0, messages: [noticeOnly] }],
}, false);
check("兼容载体通知按系统消息导出", noticeMd.includes("## SYSTEM\n\n"), true);
check("终端输出保留空行、缩进和内嵌围栏", noticeMd.includes("````text\n" + output + "\n````"), true);
check("思考中的裸标签保持字面含义", boundary.includes("&lt;i> &lt;s> &lt;script> &lt;style>"), true);
check("保护行内示例，按原长度补齐围栏", boundary.includes("`<script>`\n\n````html\n<style>\n```\n````\n\n"), true);
check("注释及折叠块不跨越消息", boundary.includes("&lt;!-- interrupted") && boundary.includes("</details>\n\n~~~~js"), true);
check("波浪围栏与公式不吞掉下文", boundary.includes("x()\n~~~~\n\n$$\nx+y\n$$\n\n**TAIL_TEST**"), true);
check("隐藏思考时没有残留标签", convertMessageToMarkdown(boundaryMessage, false).includes("literal"), false);

if (failed > 0) {
  console.log(`\n${failed} check(s) FAILED`);
  process.exit(1);
}
console.log("\nALL PASS");
