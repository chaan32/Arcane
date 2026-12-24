#!/usr/bin/env bash
set -u
trap 'exit 130' INT
trap 'exit 143' TERM

script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)" || exit 1
if ! command -v k6 >/dev/null 2>&1; then
  printf 'k6 명령을 찾을 수 없습니다.\n' >&2
  exit 1
fi

export ARCANE_API_URL="${ARCANE_API_URL:-http://localhost:8080}"
export RPS="${RPS:-5}" DURATION="${DURATION:-30s}"
export TEST_RUN_ID="${TEST_RUN_ID:-$(date +%Y%m%d-%H%M%S)}"
result_dir="${RESULT_DIR:-$script_dir/results/$TEST_RUN_ID}"
mkdir -p "$result_dir" || exit 1

failures=0
skipped=0
runs=0

run_k6() {
  local label="$1"
  shift
  runs=$((runs + 1))
  printf '\n===== %02d. %s =====\n' "$runs" "$label"
  printf '%02d\t%s\t%s RPS / %s\n' "$runs" "$label" "${TEST_RPS:-$RPS}" "$DURATION" >> "$result_dir/index.tsv"
  local status=0
  k6 run --summary-export "$result_dir/$(printf '%02d' "$runs").json" "$@" || status=$?
  case "$status" in
    105|130|143) exit "$status" ;;
  esac
  if (( status != 0 )); then
    printf '실패: %s · 위 결과를 확인해 주세요.\n' "$label" >&2
    failures=$((failures + 1))
  fi
}

skip() {
  skipped=$((skipped + 1))
  printf '건너뜀: %s · %s\n' "$1" "$2"
}

has_inputs() {
  local label="$1"
  shift
  local input
  for input in "$@"; do
    if [[ -z "${!input:-}" ]]; then
      skip "$label" "$input 필요"
      return 1
    fi
  done
}

endpoint() {
  local name="$1" label="$2"
  shift 2
  if has_inputs "$label" "$@"; then
    run_k6 "$label" -e "HTTP_CASE=$name" "$script_dir/http-api.js"
  fi
}

external() {
  local name="$1" label="$2"
  shift 2
  if [[ "${RUN_EXTERNAL:-0}" == 1 ]]; then
    TEST_RPS="${EXTERNAL_RPS:-1}" endpoint "$name" "$label" "$@"
  else
    skip "$label" '외부 API를 사용할 수 있음 · RUN_EXTERNAL=1로 실행'
  fi
}

write_case() {
  local name="$1" label="$2"
  shift 2
  if [[ "${RUN_WRITES:-0}" == 1 ]]; then
    TEST_RPS="${WRITE_RPS:-1}" endpoint "$name" "$label" "$@"
  else
    skip "$label" '테스트 데이터를 변경함 · RUN_WRITES=1로 실행'
  fi
}

upload() {
  local label="$1" fixture="$2"
  if [[ "${RUN_WRITES:-0}" != 1 ]]; then
    skip "$label" '테스트 객체를 업로드함 · RUN_WRITES=1로 실행'
  elif [[ ! -r "$fixture" ]]; then
    skip "$label" '읽을 수 있는 PNG/JPG 테스트 파일 경로 필요'
  else
    TEST_UPLOAD_FILE="$fixture" write_case image_upload "$label" USER_TOKEN
  fi
}

run_k6 '소환사 자동완성 · 동일 검색어' -e "KEYWORDS=${AUTO_KEYWORD:-hide}" "$script_dir/summoner-autocomplete.js"
if has_inputs '소환사 자동완성 · 여러 검색어' KEYWORDS; then
  if [[ "$KEYWORDS" == *,* ]]; then
    run_k6 '소환사 자동완성 · 여러 검색어' "$script_dir/summoner-autocomplete.js"
  else
    skip '소환사 자동완성 · 여러 검색어' 'KEYWORDS에 쉼표로 여러 검색어 지정'
  fi
fi
run_k6 'MySQL 소환사 검색' -e READ_CASE=mysql "$script_dir/summoner-reads.js"
run_k6 'Elasticsearch 소환사 검색' -e READ_CASE=elasticsearch "$script_dir/summoner-reads.js"
if has_inputs '저장 전적 조회' GAME_NAME TAG_LINE; then
  run_k6 '저장 전적 조회' -e READ_CASE=stored_matches "$script_dir/summoner-reads.js"
fi

external profile '소환사 프로필 · 동일 소환사' GAME_NAME TAG_LINE
external profile_mixed '소환사 프로필 · 여러 소환사' SUMMONER_IDS
external mastery '챔피언 숙련도 · 동일 소환사' GAME_NAME TAG_LINE
external mastery_mixed '챔피언 숙련도 · 여러 소환사' SUMMONER_IDS
external matches_page_1 '라이브 전적 API · 첫 페이지' GAME_NAME TAG_LINE
external matches_page_2 '라이브 전적 API · 다음 페이지' GAME_NAME TAG_LINE
external timeline '경기 상세 타임라인 · 동일 경기' MATCH_ID
external timeline_mixed '경기 상세 타임라인 · 여러 경기' MATCH_IDS
endpoint ranking_1 '랭킹 · 첫 페이지'
endpoint ranking_2 '랭킹 · 다음 페이지'
endpoint champion_list '챔피언 분석 · 목록'
endpoint champion_tier '챔피언 분석 · 포지션 티어'
endpoint champion_detail_matchups '챔피언 분석 · 상세와 상성'
endpoint guide_list '공략 · 목록'
endpoint guide_page '공략 · 목록 첫 페이지(20개)'
endpoint guide_page_deep '공략 · 목록 깊은 페이지(51번째)'
endpoint guide_detail '공략 · 본문' GUIDE_ID
endpoint guide_search '공략 · 검색' GUIDE_KEYWORD
write_case guide_create '공략 · 작성' USER_TOKEN
write_case guide_edit '공략 · 수정' USER_TOKEN GUIDE_ID
write_case guide_comment '공략 · 댓글 작성' USER_TOKEN GUIDE_ID
write_case guide_like '공략 · 좋아요' USER_TOKEN GUIDE_ID
write_case guide_dislike '공략 · 싫어요' USER_TOKEN GUIDE_ID
if [[ -n "${GUIDE_ID_RANGE:-}" ]]; then
  write_case guide_like_spread '공략 · 좋아요(여러 공략)' USER_TOKEN GUIDE_ID_RANGE
fi
endpoint chat_rooms '채팅 · 방 목록' USER_TOKEN
endpoint chat_small '채팅 · 메시지가 적은 방' USER_TOKEN CHAT_ROOM_ID
endpoint chat_large '채팅 · 메시지가 많은 방' USER_TOKEN CHAT_LARGE_ROOM_ID
if [[ -n "${CHAT_LARGE_ROOM_ID:-}${CHAT_ROOM_ID:-}" ]]; then
  endpoint chat_older '채팅 · 이전 대화' USER_TOKEN CHAT_BEFORE_ID
else
  skip '채팅 · 이전 대화' 'CHAT_LARGE_ROOM_ID 또는 CHAT_ROOM_ID 필요'
fi
TEST_RPS="${LOGIN_RPS:-1}" endpoint login '로그인 · 테스트 계정' LOGIN_ID LOGIN_PASSWORD
endpoint me '내 정보' USER_TOKEN
endpoint patch_list '패치노트 · 저장된 목록'
endpoint patch_detail '패치노트 · 저장된 본문' PATCH_NOTE_ID
external riot_patch_list 'Riot 패치노트 · 목록'
endpoint meta_champion '게임 메타 · 챔피언'
endpoint meta_runes '게임 메타 · 룬 트리'
endpoint meta_spell '게임 메타 · 소환사 주문'
endpoint patch_version '게임 메타 · 저장된 패치 버전'
upload '이미지 업로드 · 작은 파일' "${UPLOAD_FILE:-}"
upload '이미지 업로드 · 큰 파일' "${UPLOAD_LARGE_FILE:-}"
endpoint admin_dashboard '관리자 · 대시보드 상태' ADMIN_TOKEN
endpoint admin_server_status '관리자 · 서버 지표' ADMIN_TOKEN
endpoint admin_database '관리자 · DB 저장 현황' ADMIN_TOKEN

printf '\n실행 %d개 · 실패 %d개 · 건너뜀 %d개 · 결과 %s\n' "$runs" "$failures" "$skipped" "$result_dir"
(( failures == 0 ))
