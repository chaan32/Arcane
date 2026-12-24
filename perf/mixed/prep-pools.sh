#!/bin/bash
# 시험에 쓸 소환사 풀을 로컬 DB에서 뽑아 perf/mixed/results/pools.json에 쓴다.
#  hit  = 이미 갱신되어 전적이 저장된 소환사 (stored 조회와 "더 보기"에 사용)
#  miss = 아직 한 번도 갱신하지 않은 소환사 (갱신 요청에 사용, 시험이 이들의 전적을 DB에 저장한다)
set -e
cd "$(dirname "$0")"; mkdir -p results
q(){ docker exec arcane-db sh -c "mysql --default-character-set=utf8mb4 -uroot -p\"\$MYSQL_ROOT_PASSWORD\" -N arcane_db -e \"$1\" 2>/dev/null"; }
HIT=$(q "SELECT s.game_name, s.tag_line FROM summoner s WHERE s.match_refreshed_at_ms>0 AND EXISTS(SELECT 1 FROM match_participant p WHERE p.summoner_id=s.id) ORDER BY s.id")
MISS=$(q "SELECT game_name, tag_line FROM summoner WHERE (match_refreshed_at_ms IS NULL OR match_refreshed_at_ms=0) AND game_name<>'' ORDER BY id LIMIT 2000")
HIT="$HIT" MISS="$MISS" python3 -I - <<'PY'
import json,os
def rows(t): return [l.split('\t') for l in t.splitlines() if '\t' in l]
json.dump({'hit':rows(os.environ['HIT']),'miss':rows(os.environ['MISS'])},open('results/pools.json','w'),ensure_ascii=False)
print('hit',len(rows(os.environ['HIT'])),'miss',len(rows(os.environ['MISS'])))
PY
