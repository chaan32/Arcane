import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';
import { Counter, Trend } from 'k6/metrics';

const env = __ENV;
const baseUrl = (env.ARCANE_API_URL || 'http://localhost:8080').replace(/\/$/, '');
const api = '/api/v1';
const encode = encodeURIComponent;
const list = (value) => (value || '').split(',').map((item) => item.trim()).filter(Boolean);
const nonEmptyList = (value) => Array.isArray(value) && value.length > 0;
const object = (value) => value !== null && typeof value === 'object' && !Array.isArray(value);
const text = (value) => typeof value === 'string' && value.length > 0;
const hasId = (value) => object(value) && value.id != null;
const vary = (values) => values[exec.scenario.iterationInTest % values.length];

function query(parameters) {
  return Object.entries(parameters).map(([key, value]) => `${key}=${encode(value)}`).join('&');
}

function summonerQuery(mixed, extra = {}) {
  const riotId = mixed ? vary(list(env.SUMMONER_IDS)) : `${env.GAME_NAME}#${env.TAG_LINE}`;
  const split = riotId.lastIndexOf('#');
  return query({ gameName: riotId.slice(0, split), tagLine: riotId.slice(split + 1), ...extra });
}

const summonerPath = '/summoner';
const matchPage = (page) => () => `${summonerPath}/matches/${page}?${summonerQuery(false, { refresh: false })}`;
const profiles = (mixed) => () => `${summonerPath}/profile?${summonerQuery(mixed, { refresh: false })}`;
const mastery = (mixed) => () => `${summonerPath}/mastery?${summonerQuery(mixed)}`;
const timeline = (mixed) => () =>
  `${summonerPath}/match/timeline/all?${query({ matchId: mixed ? vary(list(env.MATCH_IDS)) : env.MATCH_ID })}`;
const timelineEvents = (value) => object(value) && Object.keys(value).length > 0;
const championId = env.CHAMPION_ID || '86';
const championName = encode(env.CHAMPION_NAME || 'Garen');
const guide = () => `/guides/${encode(env.GUIDE_ID)}`;
// 사용자당 공략 하나에 반응은 한 번만 남길 수 있으므로(두 번째는 409), 공략 ID 범위(GUIDE_ID_RANGE=시작-끝)를 돌아가며 반응한다.
const spreadGuide = () => {
  const [start, end] = (env.GUIDE_ID_RANGE || '').split('-').map(Number);
  return `/guides/${start + (exec.scenario.iterationInTest % (end - start + 1))}`;
};
const guideInput = () => ({
  championId: Number(championId),
  title: `[k6] ${env.TEST_RUN_ID}-${exec.scenario.iterationInTest}`,
  content: 'Arcane 부하 테스트용 본문입니다.',
});
const chat = (roomId, beforeId) => () => {
  const params = beforeId ? { size: 50, beforeId } : { size: 50 };
  return `/chat/rooms/${encode(roomId)}?${query(params)}`;
};
const chatHistory = (value) => hasId(value) && Array.isArray(value.messages);
const ranking = (page) => () => `/ranker/all/${page}`;
const ranked = (page) => (value) => value?.currentPage === page && nonEmptyList(value.rankers);
const member = env.USER_TOKEN;
const admin = env.ADMIN_TOKEN;
const imagePath = env.TEST_UPLOAD_FILE;
const responseSize = new Trend('response_size_kib');
const rateLimited = new Counter('rate_limited_responses');
const requests = {
  profile: { path: profiles(false), valid: object },
  profile_mixed: { path: profiles(true), valid: object },
  mastery: { path: mastery(false), valid: nonEmptyList },
  mastery_mixed: { path: mastery(true), valid: nonEmptyList },
  matches_page_1: { path: matchPage(1), valid: nonEmptyList },
  matches_page_2: { path: matchPage(2), valid: nonEmptyList },
  timeline: { path: timeline(false), valid: timelineEvents },
  timeline_mixed: { path: timeline(true), valid: timelineEvents },
  ranking_1: { path: ranking(1), valid: ranked(1) },
  ranking_2: { path: ranking(2), valid: ranked(2) },
  champion_list: { path: '/analysis/champions', valid: nonEmptyList },
  champion_tier: { path: `/analysis/tier/${encode(env.POSITION || 'TOP')}`, valid: nonEmptyList },
  champion_detail_matchups: { path: `/analysis/championDetail/${championName}`, valid: nonEmptyList },
  guide_list: { path: '/guides', valid: nonEmptyList },
  guide_page: { path: '/guides/page?page=0&size=20', valid: (value) => nonEmptyList(value?.items) && value.total > 0 },
  guide_page_deep: { path: '/guides/page?page=50&size=20', valid: (value) => nonEmptyList(value?.items) },
  guide_detail: { path: guide, valid: (value) => hasId(value) && text(value.content) },
  guide_search: {
    path: () => `/guides/search?${query({ keyword: env.GUIDE_KEYWORD, engine: env.GUIDE_SEARCH_ENGINE || 'elasticsearch', limit: 20 })}`,
    valid: (value) => nonEmptyList(value?.results),
  },
  guide_create: { method: 'POST', path: '/guides', body: guideInput, status: 201, token: member, valid: hasId },
  guide_edit: { method: 'PATCH', path: guide, body: guideInput, token: member, valid: hasId },
  guide_comment: {
    method: 'POST', path: () => `${guide()}/comments`, status: 201, token: member, valid: hasId,
    body: () => ({ content: `[k6] ${env.TEST_RUN_ID}-${exec.scenario.iterationInTest}` }),
  },
  guide_like: {
    method: 'POST', path: () => `${guide()}/reactions`, token: member,
    body: () => ({ type: 'LIKE' }), valid: (value) => text(value?.message),
  },
  guide_dislike: {
    method: 'POST', path: () => `${guide()}/reactions`, token: member,
    body: () => ({ type: 'DISLIKE' }), valid: (value) => text(value?.message),
  },
  guide_like_spread: {
    method: 'POST', path: () => `${spreadGuide()}/reactions`, token: member,
    body: () => ({ type: 'LIKE' }), valid: (value) => text(value?.message),
  },
  chat_rooms: { path: '/chat/rooms', token: member, valid: nonEmptyList },
  chat_small: { path: chat(env.CHAT_ROOM_ID), token: member, valid: chatHistory },
  chat_large: { path: chat(env.CHAT_LARGE_ROOM_ID), token: member, valid: chatHistory },
  chat_older: {
    path: chat(env.CHAT_LARGE_ROOM_ID || env.CHAT_ROOM_ID, env.CHAT_BEFORE_ID),
    token: member, valid: (value) => chatHistory(value) && nonEmptyList(value.messages),
  },
  login: {
    method: 'POST', path: '/user/login', body: () => ({ loginId: env.LOGIN_ID, loginPw: env.LOGIN_PASSWORD }),
    valid: (value) => text(value?.token),
  },
  me: { path: '/user/me', token: member, valid: (value) => value?.userId != null },
  patch_list: { path: '/patch-notes', valid: nonEmptyList },
  patch_detail: { path: () => `/patch-notes/${encode(env.PATCH_NOTE_ID)}`, valid: hasId },
  riot_patch_list: {
    path: `/patchnote/riot?${query({ fromYear: env.PATCH_FROM_YEAR || 2026 })}`,
    valid: (value) => nonEmptyList(value?.patches),
  },
  meta_champion: { path: `/champion/id/${encode(championId)}`, valid: object },
  meta_runes: { path: '/rune/tree', valid: nonEmptyList },
  meta_spell: { path: `/summoner-spell/${encode(env.SPELL_ID || 4)}`, valid: object },
  patch_version: { path: '/game-data/patch-version?live=false', valid: (value) => text(value?.version) },
  image_upload: {
    method: 'POST', path: '/storage/guide-images', token: member, multipart: true,
    valid: (value) => text(value?.url) && value.size > 0,
  },
  admin_dashboard: { path: '/admin/dashboard?includeLogs=false', token: admin, valid: (value) => object(value?.serverStatus) },
  admin_server_status: { path: '/admin/server-status', token: admin, valid: (value) => object(value?.memory) },
  admin_database: {
    path: '/admin/database-inventory', token: admin,
    valid: (value) => value?.mysql?.available === true && value?.mongodb?.available === true,
  },
};

const testCase = env.HTTP_CASE;
if (!Object.prototype.hasOwnProperty.call(requests, testCase)) {
  throw new Error('HTTP_CASE를 지정해 주세요. run-http-suite.sh에서 전체 항목을 실행할 수 있습니다.');
}

const selected = requests[testCase];
const image = selected.multipart ? open(imagePath, 'b') : undefined;
const imageFileName = selected.multipart ? imagePath.split('/').pop() : '';
const imageMime = /\.png$/i.test(imageFileName) ? 'image/png' : 'image/jpeg';

export const options = {
  scenarios: {
    [testCase]: {
      executor: 'constant-arrival-rate',
      rate: Number(env.TEST_RPS || env.RPS || 5),
      timeUnit: '1s',
      duration: env.DURATION || '30s',
      preAllocatedVUs: Number(__ENV.PRE_VUS || 5),
      maxVUs: Number(__ENV.MAX_VUS || 20),
    },
  },
  summaryTrendStats: ['med', 'p(95)', 'p(99)'],
  thresholds: {
    checks: ['rate==1'],
    http_req_failed: ['rate<0.01'],
    http_req_duration: [`p(95)<${__ENV.P95_MS || 1000}`, `p(99)<${__ENV.P99_MS || 2000}`],
  },
};

export default function () {
  const path = typeof selected.path === 'function' ? selected.path() : selected.path;
  const headers = selected.token ? { Authorization: `Bearer ${selected.token}` } : {};
  let body = null;
  if (selected.multipart) {
    body = { file: http.file(image, imageFileName, imageMime) };
  } else if (selected.body) {
    headers['Content-Type'] = 'application/json';
    body = JSON.stringify(selected.body());
  }

  const expectedStatus = selected.status || 200;
  const response = http.request(selected.method || 'GET', baseUrl + api + path, body, {
    headers,
    tags: { name: testCase },
    redirects: 0,
    responseCallback: http.expectedStatuses(expectedStatus),
  });
  let payload;
  try {
    payload = response.json();
  } catch {
    payload = null;
  }
  check(response, {
    '예상 HTTP 상태': (result) => result.status === expectedStatus,
    '응답 내용 확인': () => selected.valid(payload),
  });
  rateLimited.add(response.status === 429 ? 1 : 0);

  if (response.status === expectedStatus) {
    const bytes = encodeURIComponent(response.body).replace(/%[0-9A-F]{2}/g, 'x').length;
    responseSize.add(bytes / 1024);
  }
}
