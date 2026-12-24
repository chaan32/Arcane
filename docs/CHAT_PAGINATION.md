# 로컬 채팅 조회와 실시간 응답

- 방 목록은 마지막 메시지 1개와 서버가 집계한 `unreadCount`를 반환한다.
- `GET /api/v1/chat/rooms/{roomId}?beforeId={messageId}&size=50`: 참여자만 조회할 수 있다. `size`는 1~100, 기본 50이다.
- 메시지 ID 내림차순으로 `size+1`개만 읽고 응답은 ID 오름차순이다. `hasMore`가 true이면 `nextBeforeId`를 다음 요청에 전달한다. 오프셋은 사용하지 않는다.
- `historyLoaded`는 목록 요약이 아닌 실제 대화 페이지를 불러왔는지 나타낸다. 전체 과거 대화가 있는지는 `hasMore`로 판단한다.
- 방 열기·차단 응답도 최대 최근 50개로 제한한다. 두 프론트 채팅 화면은 이전 페이지를 병합하고 스크롤 위치를 보존한다.
- POST 메시지 응답 및 방 WebSocket 이벤트에는 저장한 메시지 1개만 담는다. 개인 알림에는 방 메타데이터, 마지막 메시지 1개와 해당 사용자의 안 읽은 개수를 담는다.
- STOMP `/pub/chat/rooms/{roomId}/read` 본문은 `{ "throughMessageId": 123 }`이다. 반드시 해당 방의 메시지여야 하며, 자신이 보낸 메시지를 제외한 그 ID 이하 메시지만 SQL UPDATE로 읽음 처리한다.
- 읽음 알림은 `{ "type": "read", "roomId": 1, "readerId": 2, "throughMessageId": 123, "unreadCount": 0 }` 형태이다. 전체 대화나 메시지 ID 목록을 전송하지 않는다.
- 클라이언트는 메시지 ID로 중복을 제거하고 읽음 경계를 유지한다. 늦게 도착한 요약이나 과거 페이지가 이미 적용한 읽음 표시를 되돌리지 않는다.

## 검증

`GuideChatServiceTest`, `StompJwtChannelInterceptorTest`: 서비스 및 STOMP 접근 제어 단위 테스트.
`ChatWebSocketIT`: 격리된 MySQL DB와 임시 HTTP/WebSocket 포트에서 123개 대화 페이지 조회, 중복/누락, 새로운 메시지의 읽음 제외, 타인 대화 HTTP 403, 타인 구독 거부, /sub 직접 전송 거부, 정상 전달과 토큰 폐기 확인.

통합 테스트는 `ARCANE_TEST_ISOLATED_DB=arcane_verify_<임의문자>`가 있을 때만 실행한다. 해당 이름의 빈 DB를 별도로 만들고 테스트 DB 계정으로 실행한다. 테스트는 그 DB에 `create-drop`을 사용하므로 기존 데이터베이스를 지정하지 않는다. 관리 포트는 임의 포트이며 Kafka consumer와 데이터 초기화/수집 스케줄러는 비활성화한다.

프론트: `npm test`, `npx tsc --noEmit --incremental false`, 수정 파일 ESLint 검사.
프로토콜이 변경되었으므로 로컬 확인 시 백엔드와 프론트 모두 최신 코드를 실행해야 한다.
