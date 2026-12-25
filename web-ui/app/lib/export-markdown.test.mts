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
  formatExportTimestamp,
  sanitizeExportFileName,
} = await import("./export-markdown");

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

if (failed > 0) {
  console.log(`\n${failed} check(s) FAILED`);
  process.exit(1);
}
console.log("\nALL PASS");
