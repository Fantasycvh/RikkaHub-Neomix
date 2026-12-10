import assert from "node:assert/strict";
import { test } from "node:test";
import { createElement } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { Streamdown } from "streamdown";
import remarkMath from "remark-math";
import rehypeKatex from "rehype-katex";
import rehypeRaw from "rehype-raw";
import rehypeSanitize from "rehype-sanitize";
import { MARKDOWN_SANITIZE_SCHEMA } from "./sanitize-schema";

// Exercise the actual Streamdown -> remark-math -> raw -> sanitize pipeline.
// The code renderer needs both math classes to distinguish inline and block source.
function render(content: string, enableLatex = false): string {
  return renderToStaticMarkup(
    createElement(Streamdown, {
      mode: "static",
      remarkPlugins: [remarkMath],
      rehypePlugins: enableLatex
        ? [
            [rehypeKatex, { trust: false, strict: false }],
            rehypeRaw,
            [rehypeSanitize, MARKDOWN_SANITIZE_SCHEMA],
          ]
        : [rehypeRaw, [rehypeSanitize, MARKDOWN_SANITIZE_SCHEMA]],
      components: {
        code: ({ className, children }) => createElement("code", { className }, children),
        pre: ({ children }) => createElement("pre", null, children),
      },
      children: content,
    }),
  );
}

test("disabled math keeps inline source inside its paragraph", () => {
  const html = render("before $x^2 + y^2$ after");
  assert.match(html, /<p[^>]*>before <code class="language-math math-inline">x\^2 \+ y\^2<\/code> after<\/p>/);
  assert.doesNotMatch(html, /<pre|katex/);
});

test("disabled math keeps the display marker and multiline source", () => {
  const html = render("$$\n\\frac{a}{b}\n+ c\n$$");
  assert.match(html, /<pre><code class="language-math math-display">\\frac\{a\}\{b\}\n\+ c\n?<\/code><\/pre>/);
  assert.doesNotMatch(html, /katex/);
});

test("ordinary fenced code retains its language", () => {
  assert.match(render("```js\nconst x = 1;\n```"), /<code class="language-js">const x = 1;/);
});

test("the added math classes do not admit unrelated code classes or unsafe HTML", () => {
  const html = render(
    '<code class="language-js math-inline math-display unexpected" onclick="alert(1)">x</code>\n\n' +
      '<script>alert(1)</script><img src="x" onerror="alert(1)">' +
      '<a href="javascript:alert(1)">link</a>',
  );
  assert.match(html, /class="language-js math-inline math-display"/);
  assert.doesNotMatch(html, /unexpected|onclick|onerror|<script|javascript:/);
});

test("enabled math still renders through KaTeX", () => {
  const html = render("$x^2$\n\n$$\ny^2\n$$", true);
  assert.match(html, /class="katex"/);
  assert.match(html, /class="katex-display"/);
  assert.doesNotMatch(html, /<code/);
});
