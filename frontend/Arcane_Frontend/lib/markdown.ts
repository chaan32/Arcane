const escapeHtml = (value: string) =>
  value
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#039;");

// 허용 목록에 없는 주소(javascript:, data: 등)는 링크나 이미지로 만들지 않는다
const SAFE_LINK = /^(https?:\/\/|mailto:|\/(?!\/)|#)/i;
const SAFE_IMAGE = /^(https?:\/\/|\/(?!\/))/i;

const renderInlineMarkdown = (value: string) => {
  // 완성된 태그는 자리표시자로 빼 둔다. 뒤 단계의 치환이 속성 안을 건드리면 XSS가 된다
  const tags: string[] = [];
  const keep = (tag: string) => `\u0000${tags.push(tag) - 1}\u0000`;

  let html = escapeHtml(value.replaceAll("\u0000", ""));

  html = html.replace(/!\[([^\]]*)\]\(([^)\s]+)\)/g, (_match, alt, src) => {
    if (!SAFE_IMAGE.test(src)) return alt;

    const isItemIcon = src.includes("/img/item/");
    const className = isItemIcon
      ? "mx-1 my-2 inline-block h-12 w-12 rounded-lg border border-line bg-tint object-cover align-middle"
      : "my-4 max-h-[28rem] w-full rounded-xl border border-line object-cover";

    return keep(
      `<img src="${src}" alt="${alt}" loading="lazy" decoding="async" class="${className}" />`
    );
  });
  html = html.replace(
    /\[([^\]]+)\]\(([^)\s\u0000]+)\)/g,
    (_match, label, href) =>
      SAFE_LINK.test(href)
        ? `${keep(`<a href="${href}" target="_blank" rel="noopener noreferrer" class="font-bold text-primary underline decoration-primary-line underline-offset-4">`)}${label}${keep("</a>")}`
        : label
  );
  html = html.replace(/\*\*([^*]+)\*\*/g, "<strong>$1</strong>");
  html = html.replace(/\*([^*]+)\*/g, "<em>$1</em>");
  html = html.replace(
    /`([^`]+)`/g,
    '<code class="rounded-md bg-tint px-1.5 py-0.5 text-primary-strong">$1</code>'
  );

  return html.replace(
    /\u0000(\d+)\u0000/g,
    (_match, index) => tags[Number(index)]
  );
};

export const markdownToHtml = (markdown: string) => {
  const lines = markdown.replace(/\r\n/g, "\n").split("\n");
  const blocks: string[] = [];
  let listItems: string[] = [];
  let orderedListItems: string[] = [];
  let quoteLines: string[] = [];
  let codeLines: string[] = [];
  let isCodeBlock = false;

  const flushList = () => {
    if (listItems.length > 0) {
      blocks.push(`<ul>${listItems.join("")}</ul>`);
      listItems = [];
    }
    if (orderedListItems.length > 0) {
      blocks.push(`<ol>${orderedListItems.join("")}</ol>`);
      orderedListItems = [];
    }
  };

  const flushQuote = () => {
    if (quoteLines.length > 0) {
      blocks.push(`<blockquote>${quoteLines.join("<br />")}</blockquote>`);
      quoteLines = [];
    }
  };

  lines.forEach((line) => {
    if (line.trim().startsWith("```")) {
      if (isCodeBlock) {
        blocks.push(
          `<pre><code>${escapeHtml(codeLines.join("\n"))}</code></pre>`
        );
        codeLines = [];
        isCodeBlock = false;
      } else {
        flushList();
        flushQuote();
        isCodeBlock = true;
      }
      return;
    }

    if (isCodeBlock) {
      codeLines.push(line);
      return;
    }

    if (line.trim() === "") {
      flushList();
      flushQuote();
      return;
    }

    const headingMatch = /^(#{1,3})\s+(.+)$/.exec(line);
    if (headingMatch) {
      flushList();
      flushQuote();
      const level = headingMatch[1].length;
      blocks.push(
        `<h${level}>${renderInlineMarkdown(headingMatch[2])}</h${level}>`
      );
      return;
    }

    if (/^[-*]\s+/.test(line)) {
      flushQuote();
      if (orderedListItems.length > 0) {
        blocks.push(`<ol>${orderedListItems.join("")}</ol>`);
        orderedListItems = [];
      }
      listItems.push(
        `<li>${renderInlineMarkdown(line.replace(/^[-*]\s+/, ""))}</li>`
      );
      return;
    }

    if (/^\d+\.\s+/.test(line)) {
      flushQuote();
      if (listItems.length > 0) {
        blocks.push(`<ul>${listItems.join("")}</ul>`);
        listItems = [];
      }
      orderedListItems.push(
        `<li>${renderInlineMarkdown(line.replace(/^\d+\.\s+/, ""))}</li>`
      );
      return;
    }

    if (line.startsWith(">")) {
      flushList();
      quoteLines.push(renderInlineMarkdown(line.replace(/^>\s?/, "")));
      return;
    }

    flushList();
    flushQuote();
    blocks.push(`<p>${renderInlineMarkdown(line)}</p>`);
  });

  flushList();
  flushQuote();

  if (isCodeBlock && codeLines.length > 0) {
    blocks.push(`<pre><code>${escapeHtml(codeLines.join("\n"))}</code></pre>`);
  }

  return blocks.join("");
};
