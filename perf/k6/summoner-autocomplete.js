import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';
import { Trend } from 'k6/metrics';

// 테스트할 서버 주소. 환경변수 ARCANE_API_URL이 없으면 localhost:8080 사용
// replace(/\/$/, '')는 끝의 '/'를 하나 제거해서 뒤에 경로를 붙일 때 '//'가 되는 걸 막음
const baseUrl = (__ENV.ARCANE_API_URL || 'http://localhost:8080').replace(/\/$/, '');

// 검색 키워드 목록. "hide,faker" 같은 문자열을 쉼표로 자르고(split),
// 앞뒤 공백을 제거한 뒤(trim), 빈 문자열을 걸러냄(filter(Boolean)). 기본값은 'hide'
const keywords = (__ENV.KEYWORDS || 'hide').split(',').map((keyword) => keyword.trim()).filter(Boolean);

// 응답 본문 크기(KiB)를 기록할 커스텀 메트릭. 결과 요약에 'response_size_kib'로 출력됨
const responseSize = new Trend('response_size_kib');

// k6가 읽어가는 테스트 설정 (이름이 반드시 options여야 함)
export const options = {
  // 시나리오 설정
  scenarios: {
    autocomplete: {
      // 응답 속도와 상관없이 정해진 속도로 반복을 계속 시작하는 방식
      executor: 'constant-arrival-rate',
      // timeUnit당 시작할 반복 횟수. 환경변수는 문자열이라 Number()로 변환, 기본값 5
      rate: Number(__ENV.RPS || 5),
      timeUnit: '1s', // rate의 기준 시간. 즉 1초에 5회 (반복 1회 = 요청 1회라서 5 RPS)
      duration: __ENV.DURATION || '30s',  // 테스트 지속 시간; 기본값 30초
      // 시작 전에 미리 만들어둘 VU(가상 유저) 수
      // 응답이 느려 VU가 부족할 때 늘릴 수 있는 최대치
      // 이걸로도 부족하면 해당 반복은 실행되지 않고 dropped_iterations로 집계됨
      preAllocatedVUs: Number(__ENV.PRE_VUS || 5),
      maxVUs: Number(__ENV.MAX_VUS || 20),
    },
  },
  // 결과 요약에 표시할 통계: 중앙값, 95백분위수, 99백분위수
  summaryTrendStats: ['med', 'p(95)', 'p(99)'],
  // 테스트 합격 기준: check 성공률이 100%여야 함. 하나라도 실패하면 테스트 전체가 실패 처리됨
  thresholds: {
    checks: ['rate==1'],
    http_req_failed: ['rate<0.01'],
    http_req_duration: [`p(95)<${__ENV.P95_MS || 1000}`, `p(99)<${__ENV.P99_MS || 2000}`],
  },
};

// 각 VU가 반복마다 실행하는 함수
export default function () {
  // 키워드를 순서대로 돌아가며 선택. __ITER는 현재 VU의 반복 번호(0부터 시작)
  // 전체 공통 번호가 아니라 VU마다 따로 세는 값임
  const keyword = keywords[exec.scenario.iterationInTest % keywords.length];

  // 요청 부분!  -> 소환사 자동완성 API
  const response = http.get(`${baseUrl}/api/v1/summoner/contain/${encodeURIComponent(keyword)}`, {
    // 키워드마다 URL이 달라도 메트릭이 하나의 이름으로 묶이도록 태그 지정
    tags: { name: 'summoner_autocomplete' },
  });

  // 응답 검증. 각 항목의 키는 결과에 표시될 이름, 값은 true/false를 반환하는 검사 함수
  check(response, {
    // 상태 코드가 200인지 확인
    'HTTP 200': (result) => result.status === 200,
    // 결과가 1개 이상 들어 있는지 확인
    '자동완성 결과 있음': (result) => {
      try {
        // 응답 본문을 JSON으로 파싱
        const matches = result.json();
        // 배열이면서 비어 있지 않아야 통과
        return Array.isArray(matches) && matches.length > 0;
      } catch {
        // JSON 파싱에 실패하면(에러 페이지 등) 예외를 던지는 대신 검사 실패로 처리
        return false;
      }
    },
  });

  // 에러 응답의 크기가 통계에 섞이지 않도록 성공한 경우에만 크기를 기록
  if (response.status === 200) {
    // 본문을 URL 인코딩. 한글 같은 비ASCII 문자는 UTF-8 바이트마다 '%XX' 형태로 바뀜 (예: '가' → '%EA%B0%80')
    const encodedBody = encodeURIComponent(response.body);
    // '%XX'(1바이트)를 'x' 한 글자로 바꾸면 문자열 길이 = UTF-8 바이트 수가 됨
    // 그 값을 1024로 나눠 KiB 단위로 메트릭에 추가
    responseSize.add(encodedBody.replace(/%[0-9A-F]{2}/g, 'x').length / 1024);
  }
}