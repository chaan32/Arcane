# 장부 경쟁 상태 시험

Riot을 호출하지 않고, 게이트웨이와 가짜 업스트림, 로컬 Redis(DB 13)만 쓴다.

```bash
# 사용: node race.mjs <요청 수> <동시 호출 수> <업스트림 지연 ms> <read|reserve>
node perf/ledger-race/race.mjs 500 100 80 read      # 1번 방식: 읽어서 고르고, 호출한 쪽이 기록
node perf/ledger-race/race.mjs 500 100 80 reserve   # 2번 방식: 고르는 것과 예약이 한 번의 Lua
```

출력의 `maxPer1s_key1/2`는 어느 1초 구간에 키별로 업스트림에 도착한 최대 요청 수이고 `limit`(20)과 비교한다.
