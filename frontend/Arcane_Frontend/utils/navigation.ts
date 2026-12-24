export const getSummonerUrl = (summonerName: string) => {
  const urlName = encodeURIComponent(summonerName.replace("#", "-"));
  return `/summoner/${urlName}`;
};

// 이름에도 "-"가 들어갈 수 있으므로 마지막 "-" 뒤만 태그로 본다
export const parseSummonerSlug = (slug: string): [string, string] => {
  const decodedSlug = decodeURIComponent(slug);
  const dashIndex = decodedSlug.lastIndexOf("-");
  const tagLine = decodedSlug.slice(dashIndex + 1);

  return dashIndex > 0 && tagLine
    ? [decodedSlug.slice(0, dashIndex), tagLine]
    : [decodedSlug, "KR1"];
};
