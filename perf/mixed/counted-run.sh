#!/bin/bash
# 사용: counted-run.sh <라벨> <풀 파일> <rps> — 시험 전후 DB 건수를 같이 기록한다.
L=$1; P=$2; R=$3
q(){ docker exec arcane-db sh -c "mysql -uroot -p\"\$MYSQL_ROOT_PASSWORD\" -N arcane_db -e \"$1\" 2>/dev/null"; }
B=$(q "SELECT COUNT(*) FROM match_info"); BP=$(q "SELECT COUNT(*) FROM match_participant")
POOLS=$P caffeinate -i node run.mjs "$L" "$R" 600 300 0
A=$(q "SELECT COUNT(*) FROM match_info"); AP=$(q "SELECT COUNT(*) FROM match_participant")
echo "{\"newMatches\":$((A-B)),\"newParticipants\":$((AP-BP))}" > "results/$L.counts.json"
echo "새 경기 $((A-B))건, 새 참가자 $((AP-BP))건"
