import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';
import { Trend } from 'k6/metrics';

const baseUrl = (__ENV.ARCANE_API_URL || 'http://localhost:8080').replace(/\/$/, '');
const keywords = (__ENV.KEYWORDS || 'hide').split(',').map((keyword) => keyword.trim()).filter(Boolean);
const readCase = __ENV.READ_CASE;
const gameName = __ENV.GAME_NAME;
const tagLine = __ENV.TAG_LINE;
const searches = {
  mysql: { path: '/api/v1/summoner/search/database', engine: 'database' },
  elasticsearch: { path: '/api/v1/summoner/search/elasticsearch', engine: 'elasticsearch' },
};
const isStoredMatches = readCase === 'stored_matches';
const search = searches[readCase];

if (!search && !isStoredMatches) {
  throw new Error('READ_CASE must be mysql, elasticsearch, or stored_matches.');
}
if (isStoredMatches && (!gameName?.trim() || !tagLine?.trim())) {
  throw new Error('Set GAME_NAME and TAG_LINE for a summoner with stored matches.');
}
if (search && keywords.length === 0) {
  throw new Error('Set at least one search keyword in KEYWORDS.');
}

const responseSize = new Trend('response_size_kib');
const resultCount = new Trend('result_count');

export const options = {
  scenarios: {
    [readCase]: {
      executor: 'constant-arrival-rate',
      rate: Number(__ENV.RPS || 5),
      timeUnit: '1s',
      duration: __ENV.DURATION || '30s',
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

function requestPath() {
  if (isStoredMatches) {
    return '/api/v1/summoner/matches/stored'
      + `?gameName=${encodeURIComponent(gameName)}&tagLine=${encodeURIComponent(tagLine)}`;
  }

  const keyword = keywords[exec.scenario.iterationInTest % keywords.length];
  return `${search.path}?keyword=${encodeURIComponent(keyword)}&limit=20`;
}

export default function () {
  const response = http.get(baseUrl + requestPath(), { tags: { name: readCase } });
  let payload;
  try {
    payload = response.json();
  } catch {
    payload = null;
  }

  const results = isStoredMatches ? payload : payload?.results;
  const checks = {
    'HTTP 200': () => response.status === 200,
    [isStoredMatches ? '저장 전적 있음' : '검색 결과 있음']: () => Array.isArray(results) && results.length > 0,
  };
  if (search) {
    checks['요청한 검색 엔진 사용'] = () => payload?.engine === search.engine;
  }

  check(response, checks);

  if (response.status === 200) {
    const bytes = encodeURIComponent(response.body).replace(/%[0-9A-F]{2}/g, 'x').length;
    responseSize.add(bytes / 1024);
    if (Array.isArray(results)) {
      resultCount.add(results.length);
    }
  }
}
