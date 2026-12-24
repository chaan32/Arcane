# ARCANE 전적 게이트웨이

로컬 Compose에서 사용자 전적 API는 HTTP 게이트웨이를 사용합니다. Kafka Worker는 Redis에서 호출 예산을 공유하고 Riot Match-v5를 직접 호출합니다. 게이트웨이의 별도 Worker 경로에 적용하는 한도는 기존 호출자를 위해 유지합니다.

| 설정 | 로컬 기본값 |
| --- | --- |
| 전체 호출량 | 1초에 20건, 120초에 100건 |
| Worker 호출량 | 각 시간 구간 전체 한도의 50% |
| 동시 요청 | 전체 8개, Worker 4개 |

사용자 조회는 전체 예산에서 남은 만큼 이용할 수 있습니다. Worker는 자신의 한도와 전체 한도를 모두 통과해야 합니다. 제한에 걸린 요청은 대기열에 쌓지 않고 `429`와 `Retry-After`를 반환합니다. Riot이 직접 `429`를 반환하면 `X-Rate-Limit-Type`이 `application`일 때 해당 키, `method`일 때 해당 키와 API 종류만 쉬게 합니다. `service`와 범위를 알 수 없는 응답은 게이트웨이의 Match-v5 요청 전체에 적용합니다. `Retry-After`를 해석할 수 없으면 120초를 적용합니다.

가짜 Riot 응답으로 키 전환을 테스트할 때는 API 실행 구성에서 `RIOT_MATCH_FAILOVER_ENABLED=true`를 사용합니다. 키 1로 경기 목록을 요청할 때 키별 제한에 걸리면, 저장된 `puuid2`와 키 2로 한 번 재시도합니다. 서비스 전체나 게이트웨이 자체 한도에는 전환하지 않습니다. Worker에서도 같은 설정으로 키 전환을 테스트할 수 있습니다. 키 2의 경기 상세 응답은 10명의 PUUID가 모두 기존 소환사에 연결된 경우에만 저장 단계로 넘깁니다. 기본값은 `false`이며 운영에서는 Riot이 허용한 자격 증명 구성을 사용합니다.

## 로컬 실행

저장소 루트에서 `docker compose up -d --build match-gateway`를 실행합니다. Compose의 `api-server`는 게이트웨이를 사용하고, `worker-server`는 Redis에서 호출량을 조정한 뒤 Riot Match-v5를 직접 호출합니다. IntelliJ에서 개별 실행할 때는 실행 구성의 환경 변수에 다음 값을 넣습니다.

| 실행 구성 | `RIOT_MATCH_BASE_URL` |
| --- | --- |
| ARCANE API | `http://localhost:8090/interactive` |
| Kafka Worker | 설정 생략 시 Riot Match-v5에 직접 연결 |

`http://localhost:8090/health`로 게이트웨이 상태를 확인할 수 있습니다. Prometheus는 `arcane_match_gateway_requests_total`과 `arcane_match_gateway_inflight`를 수집합니다. `node --test gateway/server.test.mjs`는 가짜 Riot 서버로 동시 요청 할당, 두 시간 구간의 한도, `429` 이후 재개를 재현합니다.

HTTP 게이트웨이의 호출 예산은 인스턴스 메모리에 있고 프로세스 재시작 시 초기화됩니다. 여러 인스턴스를 운영하려면 공통 저장소에서 호출량을 집계해야 합니다. 포트는 로컬에서만 공개하며, Compose에서는 내부 네트워크로 호출합니다. 운영 한도는 Riot에서 승인한 값에 맞춰 Compose 환경 변수로 조정합니다.


## Kafka Worker의 Redis 호출 예산

Worker는 Redis에서 키별 1초·120초 호출량과 `429` 대기 상태를 확인하고, 선택한 키의 요청 시각을 같은 Lua 스크립트에서 기록합니다. 여러 Worker가 같은 Redis DB와 네임스페이스를 쓰면 이 예산을 공유합니다. `application` 제한은 키 전체, `method` 제한은 키와 API 종류, `service` 또는 범위를 알 수 없는 제한은 Worker의 Match-v5 호출 전체에 적용합니다.

- `RIOT_WORKER_MATCH_SHORT_LIMIT` 기본값은 키당 1초에 20건입니다.
- `RIOT_WORKER_MATCH_LONG_LIMIT` 기본값은 키당 120초에 100건입니다.
- `RIOT_WORKER_MATCH_BUDGET_NAMESPACE` 기본값은 `arcane`입니다. 같은 예산을 쓰는 Worker에 같은 값을 설정하세요.
- 가짜 Riot으로 두 키를 시험하려면 Worker에 `RIOT_MATCH_FAILOVER_ENABLED=true`, 두 테스트 키, 가짜 Riot URL을 설정합니다.

이 예산은 Worker의 Match-v5 경로에 적용됩니다. 기존 사용자 전적 API와 다른 Riot API 호출 경로는 별도입니다.

동시 호출 테스트는 Worker 디렉터리에서 `ARCANE_TEST_REDIS_PORT=6379 ARCANE_TEST_REDIS_DATABASE=13 ./gradlew test --tests '*RiotMatchBudgetTest'`로 실행합니다. 테스트는 로컬 Redis에 고유 네임스페이스를 사용하며, 그 안의 호출 기록은 TTL로 사라집니다.


## 사용자 전적 갱신

전적 페이지의 첫 조회는 `GET /api/v1/summoner/matches/stored`로 MySQL에 저장된 전적을 읽습니다. 저장된 전적이 없거나 사용자가 갱신을 누르면 `POST /api/v1/summoner/matches/refresh`가 기존 전적과 작업 ID를 즉시 반환하고, Kafka의 `arcane.match.refresh.requested`에 소환사 ID를 발행합니다.

Worker가 Redis에서 키를 선택해 Riot Match-v5를 직접 호출합니다. 이미 저장된 경기는 상세 요청에서 건너뛰고, 새 경기 저장을 끝낸 뒤 갱신 시각을 기록합니다. 프론트엔드는 `GET /api/v1/summoner/matches/refresh/{jobId}`로 상태를 확인합니다. 같은 소환사의 진행 중인 요청은 같은 작업 ID를 공유합니다.


사용자 전적 갱신에 쓸 수 있는 키가 없으면 Worker는 `Retry-After` 이후 실행할 작업을 Redis 지연 큐에 넣고 현재 Kafka 메시지를 커밋합니다. 실행 시각이 오면 Worker의 스케줄러가 그 작업을 원래 Kafka 토픽으로 돌려보냅니다. 대기 중에는 기존 전적과 재시도 상태가 화면에 표시됩니다. 작업별 지연 재시도는 최대 6회이며, 한 번의 대기는 최대 10분입니다. 이 지연 큐는 사용자 전적 갱신 토픽에 적용합니다.
