# Arcane HTTP 부하 테스트

프로젝트 루트에서 IntelliJ 백엔드를 띄운 뒤 실행합니다. 기본 주소는 `http://localhost:8080`입니다. 각 항목은 별도의 k6 실행으로 처리하고, 종료 결과를 출력한 뒤 다음 항목으로 이동합니다. 한 항목이 실패해도 뒤의 항목을 실행합니다.

## 실행

```bash
KEYWORDS='hide,실제검색어' GAME_NAME='hide on bush' TAG_LINE=KR1 \
  bash perf/k6/run-http-suite.sh
```

`RPS`와 `DURATION`의 기본값은 5회/초와 30초입니다. 외부 호출, 쓰기, 로그인은 각각 `EXTERNAL_RPS`, `WRITE_RPS`, `LOGIN_RPS`로 설정하며 기본값은 1회/초입니다. 빠르게 연결과 데이터만 확인할 때는 `RPS=1 DURATION=5s`를 사용하세요.

모든 항목은 `http_req_failed < 1%`, `p(95) < P95_MS`(기본 1000ms), `p(99) < P99_MS`(기본 2000ms)를 넘으면 실패합니다. 목표 수치는 환경 변수로 조정하세요. 높은 RPS에서는 `PRE_VUS`(기본 5)와 `MAX_VUS`(기본 20)를 늘려 k6가 먼저 한계가 되지 않게 하세요. 각 실행의 요약 JSON은 `perf/k6/results/<TEST_RUN_ID>/NN.json`(`RESULT_DIR`로 변경)에 저장되어 이전 실행과 비교할 수 있습니다.

전체 시나리오를 실행하려면 아래 테스트 데이터를 준비하고, 별도로 내보낸 환경 변수를 같은 터미널에서 사용합니다. 필요한 값이 없으면 해당 항목과 건너뛴 이유가 출력됩니다.

| 환경 변수 | 준비할 값 |
| --- | --- |
| `AUTO_KEYWORD`, `KEYWORDS` | 단일 자동완성 검색어와 비교할 검색어 목록. 기본 검색어는 `hide`입니다. 여러 검색어는 쉼표로 구분하고 각 검색어가 DB와 인덱스에서 실제로 검색되는지 확인합니다. |
| `GAME_NAME`, `TAG_LINE` | 저장된 전적이 있는 테스트 소환사의 이름과 태그. 태그에 `#`은 빼고 입력합니다. |
| `SUMMONER_IDS`, `MATCH_ID`, `MATCH_IDS` | 여러 소환사 `이름#태그,이름#태그`, 타임라인을 조회할 경기 ID 하나와 여러 개입니다. |
| `CHAMPION_ID`, `CHAMPION_NAME`, `POSITION`, `SPELL_ID` | 기본값은 각각 `86`, `Garen`, `TOP`, `4`입니다. 분석 스냅샷에 있는 챔피언을 사용하면 상세 결과를 검증할 수 있습니다. |
| `GUIDE_ID`, `GUIDE_KEYWORD` | 조회가 가능하고 테스트 계정이 수정할 수 있는 테스트 공략 ID와 검색어입니다. 공략 검색 엔진은 `GUIDE_SEARCH_ENGINE`으로 선택하고 기본값은 `elasticsearch`입니다. |
| `CHAT_ROOM_ID`, `CHAT_LARGE_ROOM_ID`, `CHAT_BEFORE_ID` | 테스트 사용자 계정이 참여한 적은 메시지 방, 많은 메시지 방, 해당 방의 이전 대화를 조회할 메시지 ID입니다. 커서는 큰 방 ID가 있으면 그 방에 적용합니다. |
| `LOGIN_ID`, `LOGIN_PASSWORD`, `USER_TOKEN`, `ADMIN_TOKEN` | 비밀번호 로그인이 가능한 정상 테스트 계정, 회원 JWT, 관리자 JWT입니다. 채팅과 공략에는 해당 데이터에 접근할 수 있는 회원 토큰을 사용합니다. |
| `PATCH_NOTE_ID` | 저장된 패치노트 하나의 ID입니다. |
| `UPLOAD_FILE`, `UPLOAD_LARGE_FILE` | 크기가 다른 PNG/JPG 테스트 이미지의 절대 경로입니다. 업로드는 백엔드에 연결된 저장소를 사용합니다. |
| `RUN_EXTERNAL=1` | 외부 API가 관여할 수 있는 프로필·숙련도·라이브 전적 페이지·경기 타임라인·Riot 패치노트 항목을 포함합니다. Riot 요청은 가짜 응답이 연결된 환경에서 부하를 측정하는 게 좋습니다. |
| `RUN_WRITES=1` | 공략 작성·수정, 댓글·반응, 이미지 업로드를 포함합니다. 테스트 DB와 버킷에서 실행하세요. 생성된 글과 이미지가 남고, 테스트 공략의 본문·반응이 바뀝니다. |

비밀번호와 토큰은 터미널에서 숨김 입력한 뒤 내보낼 수 있습니다. 아래는 zsh 예시입니다.

```zsh
read -rs 'LOGIN_PASSWORD?테스트 계정 비밀번호: '; echo
read -rs 'USER_TOKEN?테스트 사용자 JWT: '; echo
read -rs 'ADMIN_TOKEN?테스트 관리자 JWT: '; echo
export LOGIN_PASSWORD USER_TOKEN ADMIN_TOKEN
RUN_EXTERNAL=1 RUN_WRITES=1 bash perf/k6/run-http-suite.sh
unset LOGIN_PASSWORD USER_TOKEN ADMIN_TOKEN
```

공략·채팅·로그인 ID와 업로드 파일 등 나머지 값도 위 표에 따라 먼저 지정해야 합니다. 이미 돌리던 네 항목만 실행하려면 `run-summoner-reads.sh`를 사용하세요.

## 요청과 백엔드 메서드

아래 경로의 공통 접두어는 `/api/v1`입니다.

| 테스트 | 요청 | 컨트롤러 → 서비스 |
| --- | --- | --- |
| 자동완성 · 단일/여러 검색어 | GET `/summoner/contain/{keyword}` | `SummonerController.getSummonersByKeyWordV2` → `SummonerSearchService.search` |
| MySQL 검색 | GET `/summoner/search/database` | `SummonerController.searchSummonerWithDatabase` → `SummonerSearchService.searchWithDatabase` |
| Elasticsearch 검색 | GET `/summoner/search/elasticsearch` | `SummonerController.searchSummonerWithElasticsearch` → `SummonerSearchService.searchWithElasticsearch` |
| 저장 전적 | GET `/summoner/matches/stored` | `MatchRefreshController.stored` → `MatchRefreshService.stored` → `SummonerService.getStoredMatchHistory` |
| 프로필 · 동일/여러 소환사 | GET `/summoner/profile?refresh=false&…` | `SummonerController.getProfile` → `SummonerService.getProfile` |
| 숙련도 · 동일/여러 소환사 | GET `/summoner/mastery` | `SummonerController.summonerMasteryInfo` → `SummonerService.getSummonerMasteryInfo` |
| 라이브 전적 · 첫/다음 페이지 | GET `/summoner/matches/{1 또는 2}?refresh=false&…` | `SummonerController.summonerMatchesFinal` → `SummonerService.loadMatchHistory` |
| 경기 상세 타임라인 · 동일/여러 경기 | GET `/summoner/match/timeline/all?matchId=…` | `SummonerController.getMatchTimelineByParticipants` → `MatchService.findEventsByMatchId` |
| 랭킹 · 첫/다음 페이지 | GET `/ranker/all/{1 또는 2}` | `RankerController.getALLRanks` → `RankerService.getRankersByKey` |
| 챔피언 분석 목록 | GET `/analysis/champions` | `AnalysisController.getChampionStats` → `AnalysisQueryService.getChampionStats` |
| 포지션별 티어 | GET `/analysis/tier/{position}` | `AnalysisController.getPositionTier` → `AnalysisQueryService.getPositionTier` |
| 챔피언 상세와 상성 | GET `/analysis/championDetail/{championName}` | `AnalysisController.getChampionDetail` → `AnalysisQueryService.getChampionDetail` |
| 공략 목록 | GET `/guides` | `GuideRestController.list` → `GuideService.list` |
| 공략 본문 | GET `/guides/{id}` | `GuideRestController.get` → `GuideService.getDetail` |
| 공략 검색 | GET `/guides/search` | `GuideRestController.search` → `GuideSearchService.searchWithElasticsearch` 또는 `searchWithDatabase` |
| 공략 작성 | POST `/guides` | `GuideRestController.create` → `GuideService.save` |
| 공략 수정 | PATCH `/guides/{id}` | `GuideRestController.edit` → `GuideService.edit` |
| 댓글 작성 | POST `/guides/{id}/comments` | `CommentController.createGuideComment` → `CommentService.writeGuide` |
| 좋아요·싫어요 | POST `/guides/{id}/reactions` | `ReactionController.submit` |
| 채팅 방 목록 | GET `/chat/rooms` | `GuideChatController.getMyRooms` → `GuideChatService.findMyRooms` |
| 채팅 방 상세·이전 대화 | GET `/chat/rooms/{roomId}`, 이전 대화에는 `beforeId` 추가 | `GuideChatController.getRoom` → `GuideChatService.findRoom` |
| 로그인 | POST `/user/login` | `UserController.login` → `LoginAttemptLimiter.reserve` → `UserService.login` |
| 내 정보 | GET `/user/me` | `UserController.me` → `UserService.getCurrentUser` |
| 저장된 패치노트 목록·본문 | GET `/patch-notes`, `/patch-notes/{id}` | `PatchNoteController.list` / `detail` → `PatchNoteService.list` / `detail` |
| Riot 패치노트 | GET `/patchnote/riot` | `RiotPatchNoteController.findPatchNotes` → `RiotPatchNoteCrawlerService.findPatchNotes` |
| 챔피언 메타 | GET `/champion/id/{id}` | `ChampionController.getChampInfo` → `ChampionService.getChampionInfoDto` |
| 룬 트리 | GET `/rune/tree` | `RuneController.getRuneTree` → `RuneService.getRuneTree` |
| 소환사 주문 | GET `/summoner-spell/{id}` | `SummonerSpellController.getSpell` → `SummonerSpellService.findSpell` |
| 저장된 패치 버전 | GET `/game-data/patch-version?live=false` | `GameDataController.patchVersion` |
| 이미지 업로드 · 작은/큰 파일 | POST `/storage/guide-images` | `StorageController.uploadGuideImage` → `GuideImageStorageService.uploadGuideImage` |
| 관리자 대시보드 | GET `/admin/dashboard?includeLogs=false` | `AdminDashboardController.dashboard` → `AdminDashboardService.dashboard` |
| 관리자 서버 지표 | GET `/admin/server-status` | `AdminDashboardController.serverStatus` → `AdminDashboardService.serverStatus` |
| DB 저장 현황 | GET `/admin/database-inventory` | `AdminDashboardController.databaseInventory` → `DatabaseInventoryService.read` |

`/summoner/matches/stored`에는 페이지 인자가 없습니다. 별도로 측정하는 `/summoner/matches/{page}`는 `refresh=false`여도 Riot에서 경기 ID를 조회합니다. 전적 카드의 상세 정보는 전적 응답에 들어 있고, 타임라인은 별도 요청입니다. 챔피언 상성은 챔피언 상세 응답에 포함됩니다.

표에는 실행별로 `http_reqs`, `http_req_duration`, `http_req_failed`, `dropped_iterations`, `response_size_kib`를 기록합니다. 검색 결과 일치 개수, 반응 중복·저장 누락, Redis 적중률, DB 커넥션 수는 응답 검사나 서버 지표로 별도 확인합니다. 로그인 제한은 `rate_limited_responses`에서 확인할 수 있습니다.

## 요청 제한 주의
서버는 `/api/v1/summoner/**`를 IP당 분당 120회(자동완성·검색은 300회)로 제한합니다. 5 RPS는 분당 300회라 한도를 넘어 `429`가 납니다. 이 경로를 측정할 때는 서버를 `ARCANE_RATE_LIMIT_ENABLED=false`로 띄우세요.
