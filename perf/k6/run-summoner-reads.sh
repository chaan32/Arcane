#!/usr/bin/env bash
set -u

script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)" || exit 1

if ! command -v k6 >/dev/null 2>&1; then
  printf 'k6 명령을 찾을 수 없습니다.\n' >&2
  exit 1
fi

if [[ -z "${GAME_NAME:-}" || -z "${TAG_LINE:-}" ]]; then
  printf '저장 전적이 있는 소환사의 GAME_NAME과 TAG_LINE을 지정해 주세요.\n' >&2
  exit 1
fi

failures=0

run_test() {
  local label="$1"
  shift
  printf '\n===== %s =====\n' "$label"
  if ! k6 run "$@"; then
    printf '%s 테스트가 실패했습니다. 위 결과를 확인해 주세요.\n' "$label" >&2
    failures=$((failures + 1))
  fi
}

run_test '1/4 소환사 자동완성' "$script_dir/summoner-autocomplete.js"
run_test '2/4 MySQL 소환사 검색' -e READ_CASE=mysql "$script_dir/summoner-reads.js"
run_test '3/4 Elasticsearch 소환사 검색' -e READ_CASE=elasticsearch "$script_dir/summoner-reads.js"
run_test '4/4 저장 전적 조회' -e READ_CASE=stored_matches "$script_dir/summoner-reads.js"

if (( failures > 0 )); then
  printf '\n실패한 테스트 %d개\n' "$failures" >&2
  exit 1
fi
