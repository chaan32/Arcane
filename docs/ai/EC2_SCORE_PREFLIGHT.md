# EC2 배포 전 전적 점수 확인

1. 운영 MySQL과 MongoDB 백업 및 현재 실행 중인 이미지 태그를 확인한다.
2. 로컬에서 검증한 `ai/Arcane_AI/models/deeplol_score_model.joblib`을 운영 EC2에 별도로 준비한다. `.env.ec2`의 `ARCANE_AI_MODEL_FILE`에 EC2의 실제 경로를 설정한다. 상대 경로는 Compose 파일 기준이다. 모델은 AI 이미지에 포함되지 않는다.
3. 아래 해시와 EC2 모델 파일의 `sha256sum`을 대조한다.

   ```text
   e42545f65de0d1f53c17c994c07b0b0738bd20e7e8473fa5c4e306459b8f8e3e
   ```

4. EC2에서 Compose 설정을 검증하고, 변경한 이미지와 배포 시점을 확인한 후 배포를 시작한다.

   ```sh
   docker compose --env-file .env.ec2 -f docker-compose.ec2.yml config --quiet
   ```

5. 배포 직후 AI 헬스의 `model_loaded: true`와 Worker의 `matchRefresh: UP`을 확인한다. 전적 화면에서 새 경기 하나를 갱신하고 점수와 순위까지 확인한다. AI 서버는 실제 모델을 로드해야 Compose에서 healthy가 된다.

`main` push 및 `main`에서의 수동 배포는 같은 커밋에 대해 CI를 먼저 실행한다. CI 성공 후 API, Worker, AI, Gateway 이미지를 생성한다. EC2는 검사한 커밋과 Compose 파일의 커밋이 일치할 때만 서비스를 반영한다. 로컬 재채점은 운영 DB에 적용되지 않는다.

EC2의 API 전적 조회는 내부 `match-gateway:8090/interactive`를 사용한다. Kafka Worker는 로컬과 같이 Redis 호출 예산을 적용한 뒤 Riot에 연결한다. 두 번째 키 설정은 API와 Worker에 전달되며, 실제 운영 자격 증명은 EC2의 `.env.ec2`에만 둔다. `RIOT_MATCH_FAILOVER_ENABLED`는 기본값이 `false`다. 이 제품에 승인된 자격 증명 구성을 확인한 경우에만 설정하고, 양쪽의 호출 예산을 승인된 한도 내에서 운영한다. API의 키 전환에는 대상 소환사의 등록된 `puuid2`도 필요하다.

## 모델 전송

Mac에서 실제 작업본 루트로 이동한 뒤 `EC2_SSH_KEY`, `EC2_TARGET`을 평소 쓰는 키 경로와 `사용자@호스트`로 설정한다. 아래 명령은 EC2 사용자 홈에 버전이 붙은 파일을 준비한다. 실행 중인 컨테이너는 재시작하지 않는다.

```sh
ssh -i "$EC2_SSH_KEY" "$EC2_TARGET" 'mkdir -p "$HOME/arcane-models" && df -h "$HOME/arcane-models"'
scp -i "$EC2_SSH_KEY" ai/Arcane_AI/models/deeplol_score_model.joblib "$EC2_TARGET:arcane-models/deeplol-20261220.joblib.part"
ssh -i "$EC2_SSH_KEY" "$EC2_TARGET" '
  set -eu
  cd "$HOME/arcane-models"
  printf "%s  %s\n" e42545f65de0d1f53c17c994c07b0b0738bd20e7e8473fa5c4e306459b8f8e3e deeplol-20261220.joblib.part | sha256sum -c -
  mv deeplol-20261220.joblib.part deeplol-20261220.joblib
  realpath deeplol-20261220.joblib
'
```

마지막 명령이 출력한 절대 경로를 EC2 프로젝트의 `.env.ec2`에 `ARCANE_AI_MODEL_FILE`로 지정한다.

갱신 시간 수정은 MySQL `summoner.match_refreshed_at_ms` 컬럼을 사용한다. 현 설정에서는 시작 시 스키마가 갱신된다. DB 백업 후 작업하고 API·Worker 기동 로그와 새로고침 후 갱신 시각을 확인한다. 이전 `update_at`에는 여러 작업의 시간대 없는 값이 섞여 있어 지난 갱신 시각을 소급 변환하지 않는다.


회원가입·반응 변경을 반영하기 전에 운영 DB에서 아래 조회 결과가 0인지 확인한다. 닉네임 중복 그룹이 있으면 해당 데이터를 검토하고 해소한 후 유일성 제약을 적용한다. 반응 기록은 새 MySQL `reaction_claim` 테이블에 저장된다.

```sql
SELECT COUNT(*) FROM (
    SELECT nick_name FROM users
    WHERE nick_name IS NOT NULL
    GROUP BY nick_name HAVING COUNT(*) > 1
) duplicate_nicknames;
```

챔피언 티어 분석은 경기 수에 관계없이 표본을 포함한다. 이전 스냅샷에 티어가 없는 행은 미산정으로 표시하며, 새 챔피언 분석을 완료하면 티어가 계산된다.
