import assert from "node:assert/strict";
import test from "node:test";
import { markdownToHtml } from "../lib/markdown.ts";
import { getSummonerUrl, parseSummonerSlug } from "../utils/navigation.ts";

const roundTrip = (name) =>
  parseSummonerSlug(getSummonerUrl(name).replace("/summoner/", ""));

test("소환사 주소는 이름의 - 를 보존한다", () => {
  assert.deepEqual(roundTrip("a-b#KR1"), ["a-b", "KR1"]);
  assert.deepEqual(roundTrip("Hide on bush#KR1"), ["Hide on bush", "KR1"]);
  assert.deepEqual(parseSummonerSlug("Faker"), ["Faker", "KR1"]);
});

test("안전한 링크와 이미지는 그대로 만든다", () => {
  const html = markdownToHtml(
    "[공략](https://example.com/a_b) **굵게** ![아이템](https://cdn.test/img/item/1.png)"
  );
  assert.match(html, /<a href="https:\/\/example\.com\/a_b"/);
  assert.match(html, /<strong>굵게<\/strong>/);
  assert.match(
    html,
    /<img src="https:\/\/cdn\.test\/img\/item\/1\.png" alt="아이템"/
  );
  assert.match(
    markdownToHtml("[![그림](/a.png)](/b)"),
    /<a href="\/b"[^>]*><img src="\/a\.png"[^>]*><\/a>/
  );
});

test("위험한 주소는 태그로 만들지 않는다", () => {
  for (const url of [
    "javascript:alert(1)",
    "JavaScript:x",
    "data:text/html,x",
    "//evil.test",
  ]) {
    assert.doesNotMatch(markdownToHtml(`[x](${url})`), /<a /);
    assert.doesNotMatch(markdownToHtml(`![x](${url})`), /<img /);
  }
});

test("겹친 문법으로 속성을 주입할 수 없다", () => {
  for (const source of [
    "![a](/x[t](/u onerror=location=name ) )",
    "![a](/x[t](/u) onerror=alert`1` )",
    "[a](/x`onmouseover=alert(1)`)",
    '<img src=x onerror="alert(1)">',
  ]) {
    const tags = markdownToHtml(source).match(/<[a-z][^>]*>/g) ?? [];
    for (const tag of tags) {
      assert.doesNotMatch(tag.replace(/="[^"]*"/g, ""), /\son\w+/i, source);
    }
  }
});
