"use client";

import { markdownToHtml } from "@/lib/markdown";

interface MarkdownPreviewProps {
  markdown: string;
  emptyLabel?: string;
}

export default function MarkdownPreview({
  markdown,
  emptyLabel = "미리볼 내용이 없습니다.",
}: MarkdownPreviewProps) {
  if (!markdown.trim()) {
    return (
      <div className="flex min-h-[14rem] items-center justify-center rounded-xl bg-tint text-sm font-medium text-muted">
        {emptyLabel}
      </div>
    );
  }

  return (
    <div
      className="guide-markdown rounded-xl bg-white p-5 text-ink ring-1 ring-line"
      dangerouslySetInnerHTML={{ __html: markdownToHtml(markdown) }}
    />
  );
}
