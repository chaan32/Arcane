#!/usr/bin/env bash
# 24시간마다 만료되는 Riot 키 2를 운영 서버에서 교체한다.
#   ARCANE_HOST=ubuntu@서버주소 ARCANE_SSH_KEY=~/.ssh/arcane.pem ARCANE_DIR=/home/ubuntu/opt/arcane/Arcane \
#     bash scripts/update-riot-key2.sh
set -euo pipefail
: "${ARCANE_HOST:?ubuntu@서버주소 형식으로 지정하세요}" "${ARCANE_SSH_KEY:?SSH 키 파일 경로를 지정하세요}" "${ARCANE_DIR:?서버의 프로젝트 폴더를 지정하세요}"

read -rsp "새 키 2 (화면에 보이지 않음): " KEY; echo
[[ "$KEY" =~ ^RGAPI-[0-9a-fA-F-]{36}$ ]] || { echo "키 형식이 아닙니다 (RGAPI-...)"; exit 1; }

# 키가 프로세스 목록에 보이지 않도록 헤더를 표준 입력으로 넘긴다
CODE=$(printf 'header = "X-Riot-Token: %s"\n' "$KEY" | curl -s -m 10 -o /dev/null -w '%{http_code}' -K - \
  https://kr.api.riotgames.com/lol/status/v4/platform-data || true)
[[ "$CODE" == 200 ]] || { echo "Riot이 이 키를 거절했습니다 (HTTP $CODE). 서버는 바꾸지 않았습니다."; exit 1; }

REMOTE='set -euo pipefail
read -r KEY; cd "$1"; umask 077
C="docker compose --env-file .env.ec2 -f docker-compose.ec2.yml"
# 지금 돌고 있는 이미지 버전을 그대로 유지한다
ARCANE_API_IMAGE=$(docker inspect -f "{{.Config.Image}}" "$($C ps -q api-server)")
ARCANE_WORKER_IMAGE=$(docker inspect -f "{{.Config.Image}}" "$($C ps -q worker-server)")
export ARCANE_API_IMAGE ARCANE_WORKER_IMAGE
grep -v "^RIOT_API_KEY_2=" .env.ec2 > .env.ec2.new
printf "RIOT_API_KEY_2=%s\n" "$KEY" >> .env.ec2.new
mv .env.ec2.new .env.ec2
$C up -d --no-build --no-deps --wait --wait-timeout 240 api-server worker-server </dev/null'
printf '%s\n' "$KEY" | ssh -i "$ARCANE_SSH_KEY" "$ARCANE_HOST" "bash -c $(printf %q "$REMOTE") _ $(printf %q "$ARCANE_DIR")"
echo "키 2 교체 완료"
