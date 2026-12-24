# 공략글 본문 이전

새 공략글은 MySQL `guide`에 제목, 작성자, 챔피언, 집계 값과 `content_id`를 저장합니다. 본문은 MongoDB의 `guide_contents`에서 같은 ID로 읽습니다. 기존 `guide.content` 컬럼은 이전하지 않은 글을 읽기 위해 유지합니다. 이전한 글과 신규 글은 해당 칼럼에 빈 문자열을 저장합니다.

기존 글은 관리자 권한으로 `POST /api/v1/strategy/content/migrate?limit=50`을 호출해 옮깁니다. 응답의 `remaining`이 0이 될 때까지 반복할 수 있습니다. 한 요청에서 최대 100개를 처리하며 글의 작성·수정 시각은 유지됩니다. 운영 이전 전에 MySQL과 MongoDB 백업을 확보하고, 두 저장소를 사용하는 새 API 버전으로 전환한 뒤 실행합니다.

작성·수정은 MongoDB에 본문을 먼저 넣고 MySQL에서 문서 ID를 연결합니다. MySQL 작업이 롤백되면 새 문서 삭제를 시도합니다. 수정 전 본문과 삭제된 글의 본문은 MySQL 커밋 이후 만료 대상으로 표시되며, 진행 중인 조회를 위해 5분이 지난 뒤 MongoDB TTL 처리 대상이 됩니다. 본문 검색과 Elasticsearch 재색인은 현재 연결된 문서의 본문을 사용합니다. MySQL에서 이전하지 않은 글은 기존 본문으로 검색합니다.

## 공략 REST API와 DAO

공략 화면은 `/api/v1/guides`를 사용합니다. `GET /api/v1/guides?championId=86`으로 필터링할 수 있고, 검색은 `GET /api/v1/guides/search?keyword=검색어&engine=database` 또는 `engine=elasticsearch`로 요청합니다. 글 작성은 `201 Created`와 `Location`을 반환하며, 수정은 `200 OK`, 삭제는 `204 No Content`를 반환합니다. 기존 `/api/v1/strategy` 경로도 사용할 수 있습니다.

공통 예외 처리기의 오류 응답에는 HTTP 상태와 상세 메시지가 포함됩니다. 기존 클라이언트가 쓰는 `message` 필드도 제공합니다. `GuideDao`가 MySQL 메타데이터와 MongoDB 본문 연결을 담당하고, 서비스는 작성자 검사와 응답 DTO 변환을 담당합니다.
