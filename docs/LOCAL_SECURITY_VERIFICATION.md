# 로컬 보안·안정성 검증 — 2026-12-19

작업 경로: `/Users/haechan/프로젝트/arcane/Arcane`.

이 문서의 2·3·5번은 최근 보안 작업 목록의 번호이다. 초기 프로젝트 개선 목록의 번호와는 다르다. 4번(CI/CD·EC2 설정·Flyway·백업), Git 작업, 원격 배포는 이번 범위에서 제외했다.

## 구현 및 검증 결과

| 항목 | 적용 내용 | 확인 결과 |
| --- | --- | --- |
| 2. 로그인 보안 | Redis 원자적 로그인 시도 제한, OAuth 일회용 코드와 브라우저 검증값, 이메일 자동 병합 제거, 현재 계정·권한·인증 버전 검증 | 정상 로그인, 429와 Retry-After, 동일 이메일의 다른 제공자 계정 분리, 타 계정 연동 거절, 동시 코드 교환 8건 중 1건만 성공, 권한 변경·토큰 폐기 후 HTTP 차단 확인 |
| 2. 채팅 인증 유지 | 연결별 수신자 인증을 저장하고 메시지 발신·구독·수신 시 토큰 상태 확인 | 정상 참여자 메시지·개인 알림·읽음 처리 유지, 폐기된 토큰의 수신 차단 확인 |
| 3. 튜닝 관리 화면 | `/admin/tune`, JWT 기반 ADMIN 검사, 기존 `/tune.html` 주소 이동, 안전한 React 출력·CSV 다운로드 | 비로그인·일반 사용자 차단, 관리자 경기 표시, 참가자 10명 채점, CSV 10행 및 수식 주입 방지 확인 |
| 5. 외부 통신 | API·Worker 및 OAuth 프로필/토큰 교환의 연결 5초·응답 15초 제한 | 로컬 서버가 연결 후 응답하지 않는 상황에서 API·Worker 요청이 제한 시간 내 실패함을 확인 |
| 5. Kafka | API 결과 소비 및 Worker 작업 실패에 재시도·DLT 적용, DLT 발행 확인 후 실패 작업 커밋 | 실제 로컬 Kafka에서 실패 작업 총 3회 시도, 원본 메시지 DLT 보관, 다음 정상 메시지 처리, 소비 위치 이동 확인 |
| 5. 버전 | API·Worker Spring Boot 3.5.16 | Java 21 빌드·기동·회귀 테스트 통과. Boot 4.x 전환은 이번 작업에 포함하지 않음 |

## 테스트 결과

- 백엔드: 73개 성공, 실패·오류·건너뜀 0개.
- Worker: 10개 성공, 실패·오류·건너뜀 0개. Redis 호출 예산·지연 큐 테스트 포함.
- 프론트 기존 자동 테스트: 4개 성공.
- 프론트 production 빌드: 성공. 튜닝 화면의 Hook 의존성 경고 해소.
- Chrome 브라우저: 7개 시나리오 성공. 마지막 전체 실행 3회 연속 성공, 페이지 오류 0건.

초기 브라우저 실행에서 React hydration 오류가 1회 관측됐다. 이후 URL·오류 기록을 추가한 전체 실행 3회에서는 재현되지 않았다. 지속 발생 여부는 추후 사용자 사용 시 확인해야 한다.

## 검증 범위

- 자동화는 별도 MySQL DB `arcane_verify_qoyofma4`, Redis DB 14, 무작위 이름의 Kafka 검증 토픽을 사용했다. 테스트 메시지를 실제 작업 토픽에 넣지 않았다.
- 구글·네이버의 OAuth 시작 → 토큰 교환 → 사용자 프로필 → 콜백 → ARCANE 코드 교환을 로컬 모의 제공자로 검증했다. 실제 Google/Naver 서비스의 로그인·동의 화면은 자동으로 조작하지 않았다.
- 브라우저 권한·코드 교환·토큰 폐기는 실제 새 백엔드 빌드로 확인했다. 튜닝 화면의 경기 응답만 모의 참가자 10명으로 제공했다.
- Kafka 검증은 실제 브로커·실제 consumer 및 오류 처리기를 사용하되 외부 Riot 작업/상태 저장 실패를 테스트 대역으로 재현했다.
- 실제 외부 계정 로그인과 실제 Riot 호출은 위 자동 검증 결과와 별개의 확인 항목이다.

## 주요 회귀 테스트

- `backend/Arcane_Backend/src/test/java/com/arcane/Arcane/LoginSecurityIT.java`
- `backend/Arcane_Backend/src/test/java/com/arcane/Arcane/web/Chat/ChatWebSocketIT.java`
- `backend/Arcane_Backend/src/test/java/com/arcane/Arcane/common/Kafka/config/KafkaResultRecoveryIT.java`
- `backend/Arcane_Backend/src/test/java/com/arcane/Arcane/common/RestTemplateTimeoutTest.java`
- `worker/src/test/java/com/arcane/worker/kafka/config/WorkerKafkaRecoveryIT.java`
- `worker/src/test/java/com/arcane/worker/common/WorkerHttpTimeoutTest.java`

통합 테스트를 재실행할 때는 검증 전용 DB/Redis 접속 환경변수를 사용한다. `ARCANE_TEST_ISOLATED_DB=arcane_verify_...`, `ARCANE_TEST_KAFKA=127.0.0.1:9092`, `ARCANE_TEST_REDIS_PORT=6379`, `ARCANE_TEST_REDIS_DATABASE=14`를 지정하고, 애플리케이션 Kafka 리스너 자동 시작과 토픽 자동 생성은 끈 상태에서 각 모듈의 `./gradlew test`를 실행한다. Kafka 전용 테스트는 자신이 만든 토픽만 사용하고 종료 시 정리한다.

## 적용 후 동작

- OAuth 완료 URL에 JWT를 담지 않는다. 브라우저별 검증값과 일회용 코드를 서버에서 교환한다.
- `POST /api/v1/user/me/logout-all`은 현재 사용자의 기존 토큰을 모두 폐기한다. 다른 사용자의 토큰에는 영향을 주지 않는다.
- 권한은 토큰 안의 역할만 신뢰하지 않고 현재 DB의 계정·역할·인증 버전과 비교한다.
- 관리자 튜닝 화면에서 데이터 조회 요청은 `Authorization: Bearer ...`를 사용한다.
- Kafka DLT는 실패 메시지 보관소이며 자동 복구 완료를 의미하지 않는다. 원인을 고친 뒤 별도 재처리가 필요하다.

## 현재 로컬 실행 상태

- API: 검증한 `build/local-run/Arcane-auth-stability.jar`로 8080/8081 재시작 완료. `/actuator/health` 200·UP, 미인증 `/api/v1/tune/access` 401 확인.
- Worker: 실제 작업본으로 `arcane-worker:local` 재빌드 후 해당 컨테이너만 재시작 완료. 7749의 health/readiness 200·UP, matchRefresh 준비 상태 UP 확인.
- 기존 프론트 3000의 `/admin/tune` 200 확인. 검증용 production 프론트 13000과 별도 API 18081은 종료했다.
- 브라우저 검증을 위해 만든 테스트 계정 2개는 검증 DB에서 삭제했다. 실제 사용자 계정과 게시글은 테스트에 사용하지 않았다.
- Git 명령, 원격 서버 접속, 배포는 수행하지 않았다.
