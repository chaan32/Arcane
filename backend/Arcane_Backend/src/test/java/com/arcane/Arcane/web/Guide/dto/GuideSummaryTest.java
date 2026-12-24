package com.arcane.Arcane.web.Guide.dto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GuideSummaryTest {
    @Test
    void cutsPlainTextTo90CharsWithEllipsis() {
        String body = "## 제목\n" + "- 라인전 포인트를 정리합니다.\n".repeat(200);
        String summary = GuideDto.buildSummary(body);

        assertEquals(93, summary.length());
        assertEquals("...", summary.substring(90));
    }

    @Test
    void longBodyGivesSameSummaryAsItsFirst2000Chars() {
        String body = "## 핵심 운영\n" + "- 라인전에서 가장 중요한 포인트를 정리합니다.\n".repeat(500);

        assertEquals(GuideDto.buildSummary(body.substring(0, 2000)), GuideDto.buildSummary(body));
    }

    @Test
    void stripsImagesAndLinksAndKeepsShortBody() {
        assertEquals("안녕", GuideDto.buildSummary("![img](http://a/b.png)안녕 [링크](http://c)"));
        assertEquals("", GuideDto.buildSummary("  "));
        assertEquals("", GuideDto.buildSummary(null));
    }
}
