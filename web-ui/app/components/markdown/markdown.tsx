import * as React from "react";
import { useTranslation } from "react-i18next";
import { Streamdown } from "streamdown";
import { cjk } from "@streamdown/cjk";
import remarkGfm from "remark-gfm";
import remarkMath from "remark-math";
import rehypeKatex from "rehype-katex";
import rehypeRaw from "rehype-raw";
import rehypeSanitize from "rehype-sanitize";
import { cn } from "~/lib/utils";
import { getCodePreviewLanguage } from "~/components/workbench/code-preview-language";
import { useOptionalWorkbench } from "~/components/workbench/workbench-context";
import { useSettingsStore } from "~/stores";
import { MARKDOWN_SANITIZE_SCHEMA } from "./sanitize-schema";
import { normalizeLatexEnvironments } from "./latex-environments";
import { CodeBlock } from "./code-block";
import "katex/dist/katex.min.css";
// mhchem 扩展: 支持 \ce{} 等化学公式语法
import "katex/dist/contrib/mhchem.mjs";
import "./markdown.css";
import "streamdown/styles.css";

type RemarkPlugins = React.ComponentProps<typeof Streamdown>["remarkPlugins"];
type RehypePlugins = React.ComponentProps<typeof Streamdown>["rehypePlugins"];

const REMARK_PLUGINS: RemarkPlugins = [[remarkGfm, { singleTilde: false }], remarkMath];

// Regex patterns for preprocessing
const INLINE_LATEX_REGEX = /\\\((.+?)\\\)/g;
const BLOCK_LATEX_REGEX = /\\\[(.+?)\\\]/gs;
const CODE_BLOCK_REGEX = /```[\s\S]*?```|`[^`\n]*`/g;


// Preprocess markdown content
function preProcess(content: string): string {
  // 先补裸块级环境的 $$ 定界符并归一环境名：必须早于 $ / \[ \] 改写，
  // 否则已带定界符的环境会被二次包裹成 $$ $$ ... $$ $$（见 latex-environments.ts）。
  const normalized = normalizeLatexEnvironments(content);

  // Find all code block positions
  const codeBlocks: { start: number; end: number }[] = [];
  let match;
  const codeBlockRegex = new RegExp(CODE_BLOCK_REGEX.source, "g");
  while ((match = codeBlockRegex.exec(normalized)) !== null) {
    codeBlocks.push({ start: match.index, end: match.index + match[0].length });
  }

  // Check if position is inside a code block
  const isInCodeBlock = (position: number): boolean => {
    return codeBlocks.some((range) => position >= range.start && position < range.end);
  };

  // Replace inline formulas \( ... \) to $ ... $, skip code blocks
  let result = normalized.replace(
    new RegExp(INLINE_LATEX_REGEX.source, "g"),
    (match, group1, offset) => {
      if (isInCodeBlock(offset)) {
        return match;
      }
      return `$${group1}$`;
    },
  );

  // Replace block formulas \[ ... \] to $$ ... $$, skip code blocks
  result = result.replace(new RegExp(BLOCK_LATEX_REGEX.source, "gs"), (match, group1, offset) => {
    if (isInCodeBlock(offset)) {
      return match;
    }
    return `$$${group1}$$`;
  });

  return result;
}

type MarkdownProps = {
  content: string;
  className?: string;
  onClickCitation?: (id: string) => void;
  allowCodePreview?: boolean;
  isAnimating?: boolean;
};

function getNodeText(node: React.ReactNode): string {
  if (node == null || typeof node === "boolean") return "";
  if (typeof node === "string" || typeof node === "number") return String(node);
  if (Array.isArray(node)) return node.map(getNodeText).join("");
  if (React.isValidElement<{ children?: React.ReactNode }>(node)) {
    return getNodeText(node.props.children);
  }
  return "";
}

export default function Markdown({
  content,
  className,
  onClickCitation,
  allowCodePreview = true,
  isAnimating = false,
}: MarkdownProps) {
  const { t } = useTranslation("markdown");
  const workbench = useOptionalWorkbench();
  const displaySetting = useSettingsStore((state) => state.settings?.displaySetting);
  // 与 App 端一致：关闭 LaTeX 渲染时仍解析公式语法，但不交给 KaTeX，而是以等宽字体显示源码
  const enableLatex = displaySetting?.enableLatexRendering ?? true;
  const rehypePlugins = React.useMemo<RehypePlugins>(
    () =>
      enableLatex
        ? [
            // [SECURITY] trust: false —— KaTeX 的 trust 模式会放行 `\href{javascript:...}`、
            // `\includegraphics{...}`、`\htmlStyle/\htmlClass/\htmlId` 等命令，把用户/模型可控
            // 的 URL 与 HTML 属性直接渲染进 DOM；虽然紧随其后的 rehypeSanitize 会再清洗一遍，
            // 但不该把「安全」建立在「后面那个插件恰好覆盖到」上（多一条防线、少一个 XSS 面）。
            [rehypeKatex, { trust: false, strict: false }],
            rehypeRaw,
            // 必须**排在最后**：清洗的是 rehypeRaw 解析出来的真实元素（见 schema 注释）
            [rehypeSanitize, MARKDOWN_SANITIZE_SCHEMA],
          ]
        : [rehypeRaw, [rehypeSanitize, MARKDOWN_SANITIZE_SCHEMA]],
    [enableLatex],
  );
  const processedContent = React.useMemo(() => preProcess(content), [content]);
  const handlePreviewCode = React.useCallback(
    (language: string, code: string) => {
      if (!allowCodePreview || !workbench) return;

      const previewLanguage = getCodePreviewLanguage(language);
      if (!previewLanguage) return;

      workbench.openPanel({
        type: "code-preview",
        title: t("markdown.code_preview_title", {
          language: previewLanguage.toUpperCase(),
        }),
        payload: {
          language: previewLanguage,
          code,
        },
      });
    },
    [allowCodePreview, t, workbench],
  );

  return (
    <div className={cn("markdown", className)}>
      <Streamdown
        remarkPlugins={REMARK_PLUGINS}
        rehypePlugins={rehypePlugins}
        plugins={{ cjk: cjk }}
        animated={{ animation: "fadeIn", sep: 'word', duration: 150 }}
        isAnimating={isAnimating}
        controls={{code: false, mermaid: false}}
        components={{
          pre: ({ children }) => <>{children}</>,
          code: ({ className, children, ...props }) => {
            // 未启用 KaTeX 时 remark-math 输出的公式节点：行内公式按行内代码显示，块级公式按 latex 代码块显示
            if (className?.includes("math-inline")) {
              return (
                <code className="inline-code" {...props}>
                  {children}
                </code>
              );
            }
            const isMathDisplay = className?.includes("math-display") ?? false;
            const match = isMathDisplay
              ? ["", "latex"]
              : /language-([A-Za-z0-9_-]+)/.exec(className || "");
            const code = String(children).replace(/\n$/, "");
            const isBlock = code.includes("\n");

            if (match || isBlock) {
              const language = match?.[1] || "";
              return (
                <CodeBlock
                  language={language}
                  code={code}
                  showLineNumbers={displaySetting?.showLineNumbers ?? false}
                  wrapLines={displaySetting?.codeBlockAutoWrap ?? false}
                  onPreview={
                    allowCodePreview && workbench
                      ? () => {
                          handlePreviewCode(language, code);
                        }
                      : undefined
                  }
                />
              );
            }

            return (
              <code className="inline-code" {...props}>
                {children}
              </code>
            );
          },
          a: ({ href, children, ...props }) => {
            const childText = getNodeText(children).trim();

            // Citation format: [citation,domain](id)
            if (childText.startsWith("citation,")) {
              const domain = childText.substring("citation,".length);
              const id = (href || "").trim();

              if (id.length === 6) {
                return (
                  <span
                    className="citation-badge"
                    onClick={() => onClickCitation?.(id)}
                    title={domain}
                  >
                    {domain}
                  </span>
                );
              }

              if (href) {
                return (
                  <a
                    className="citation-badge"
                    href={href}
                    target="_blank"
                    rel="noopener noreferrer"
                    title={domain}
                    {...props}
                  >
                    {domain}
                  </a>
                );
              }
            }

            return (
              <a href={href} target="_blank" rel="noopener noreferrer" {...props}>
                {children}
              </a>
            );
          },
        }}
      >
        {processedContent}
      </Streamdown>
    </div>
  );
}
