package com.arcane.worker.riot.service;

import com.arcane.worker.dataset.service.SummonerIdentityStore;
import com.arcane.worker.common.logging.WorkerLogSupport;
import com.arcane.worker.exception.fail.RiotApiFatalException;
import com.arcane.worker.exception.fail.RiotApiRateLimitException;
import com.arcane.worker.exception.fail.RiotApiRetryableException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;

@Slf4j
@Service
@RequiredArgsConstructor
public class RiotMatchApiService {
    @Value("${RIOT_MATCH_BASE_URL:https://asia.api.riotgames.com}")
    private String matchBaseUrl = "https://asia.api.riotgames.com";

    private static final long UNMAPPED_RETRY_SECONDS = 10L;
    private static final long REJECTED_KEY_PAUSE_MS = 600_000L;

    // 키 2는 24시간마다 만료된다. 거절되면 잠시 쉬게 하고 키 1만 쓴다.
    private volatile long secondKeyRejectedUntil;

    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;
    private final RiotMatchBudget budget;
    private final SummonerAliasStore aliases;
    private final RestTemplate restTemplate = createRestTemplate();
    // 키 2 PUUID를 배우는 일은 응답을 막지 않는다. 밀리면 버린다.
    private final ExecutorService aliasLearner = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(200), runnable -> {
        Thread thread = new Thread(runnable, "riot-alias-learner");
        thread.setDaemon(true);
        return thread;
    }, new ThreadPoolExecutor.DiscardPolicy());

    private static RestTemplate createRestTemplate() {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(15));
        return new RestTemplate(factory);
    }

    @Value("${riot.api-key}")
    private String apiKey;

    @Value("${RIOT_API_KEY_2:}")
    private String secondApiKey;

    @Value("${RIOT_MATCH_FAILOVER_ENABLED:false}")
    private boolean matchFailoverEnabled;

    public List<String> getMatchIdsByPuuid(String puuid, int count, Integer queueId) {
        return getMatchIds(puuid, count, queueId, false);
    }

    /** 랭킹 수집용. 사용자 갱신 몫을 남기고 호출한다. */
    public List<String> getMatchIdsInBackground(String puuid, int count, Integer queueId) {
        return getMatchIds(puuid, count, queueId, true);
    }

    private List<String> getMatchIds(String puuid, int count, Integer queueId, boolean background) {
        boolean second = secondKeyEnabled();
        String alias = second ? aliases.findAlias(puuid) : null;
        try {
            return matchIds(puuid, alias, count, queueId, background);
        } catch (RiotApiRateLimitException limited) {
            // 키 1이 막혔는데 키 2용 PUUID가 아직 없으면 한 번 만들어 두고 이어서 시도한다.
            if (!second || alias != null && !alias.isBlank()) {
                throw limited;
            }
            String learned = learnAlias(puuid, background);
            if (learned == null) {
                throw limited;
            }
            return matchIds(puuid, learned, count, queueId, background);
        }
    }

    private List<String> matchIds(String puuid, String alias, int count, Integer queueId, boolean background) {
        return withBudget(background, RiotMatchBudget.Method.IDS, alias != null && !alias.isBlank(),
                (token, alternate) -> requestMatchIds(alternate ? alias : puuid, count, queueId, token));
    }

    /** 키 2로 소환사의 Riot ID를 조회해 puuid2를 저장한다. 실패하면 null. */
    String learnAlias(String puuid) {
        return learnAlias(puuid, false);
    }

    private String learnAlias(String puuid, boolean background) {
        String[] riotId = aliases.findRiotId(puuid);
        if (riotId == null) {
            return null;
        }
        try {
            reserve(background, RiotMatchBudget.Method.IDS, List.of(secondApiKey));
            URI url = UriComponentsBuilder.fromUriString(matchBaseUrl)
                    .path("/riot/account/v1/accounts/by-riot-id/{name}/{tag}")
                    .encode().buildAndExpand(riotId[0], riotId[1]).toUri();
            ResponseEntity<String> response = restTemplate.exchange(url, HttpMethod.GET,
                    new HttpEntity<>(headers(secondApiKey)), String.class);
            String alias = objectMapper.readTree(response.getBody()).path("puuid").asText("");
            return !alias.isBlank() && !alias.equals(puuid) && aliases.bind(puuid, alias) ? alias : null;
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden e) {
            authFailure(secondApiKey, e);
            return null;
        } catch (Exception unavailable) {
            log.warn(logMessage("RiotMatchApiService.learnAlias", "키 2 PUUID 조회 실패", unavailable.toString()));
            return null;
        }
    }

    private List<String> requestMatchIds(String puuid, int count, Integer queueId, String token) {
        String url = matchBaseUrl
                + "/lol/match/v5/matches/by-puuid/"
                + puuid
                + "/ids?start=0&count="
                + count
                + (queueId == null ? "" : "&queue=" + queueId);

        try {
            log.info(logMessage(
                    "RiotMatchApiService.getMatchIdsByPuuid",
                    "매치 ID 요청",
                    "puuid=" + puuid + " | count=" + count + " | queueId=" + queueId
            ));

            ResponseEntity<String> response = restTemplate.exchange(
                    url,
                    HttpMethod.GET,
                    new HttpEntity<>(headers(token)),
                    String.class
            );

            JsonNode body = objectMapper.readTree(response.getBody());
            List<String> matchIds = new ArrayList<>();
            if (body.isArray()) {
                for (JsonNode node : body) {
                    if (!node.isNull() && !node.asText().isBlank()) {
                        matchIds.add(node.asText());
                    }
                }
            }

            log.info(logMessage(
                    "RiotMatchApiService.getMatchIdsByPuuid",
                    "매치 ID 성공",
                    "puuid=" + puuid + " | count=" + matchIds.size()
            ));
            return matchIds;
        } catch (HttpClientErrorException.TooManyRequests e) {
            throw rateLimit(RiotMatchBudget.Method.IDS, token, "매치 ID 429", e);
        } catch (HttpClientErrorException.NotFound e) {
            log.warn(logMessage(
                    "RiotMatchApiService.getMatchIdsByPuuid",
                    "매치 ID 없음",
                    "puuid=" + puuid
            ));
            return List.of();
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden e) {
            throw authFailure(token, e);
        } catch (HttpServerErrorException e) {
            throw new RiotApiRetryableException("Riot API 서버 오류. status=" + e.getStatusCode(), e);
        } catch (RestClientException e) {
            throw new RiotApiRetryableException("Riot API 연결 실패. reason=" + e.getMessage(), e);
        } catch (Exception e) {
            throw new RiotApiRetryableException("Riot 매치 ID 응답 처리 실패. reason=" + e.getMessage(), e);
        }
    }

    public JsonNode getMatchDetail(String matchId) {
        return getMatchDetail(matchId, true);
    }

    /** 이 소환사가 키 2 응답에 나와도 알아볼 수 있는지. 번호를 모르면 키 2로 한 번 조회해 저장한다. */
    public boolean canUseSecondKeyFor(String puuid) {
        if (!secondKeyEnabled()) {
            return false;
        }
        String alias = aliases.findAlias(puuid);
        return alias != null && !alias.isBlank() || learnAlias(puuid) != null;
    }

    public JsonNode getMatchDetail(String matchId, boolean secondKeyAllowed) {
        return getMatchDetail(matchId, secondKeyAllowed, false);
    }

    /** 랭킹 수집용. 사용자 갱신 몫을 남기고 호출한다. */
    public JsonNode getMatchDetailInBackground(String matchId) {
        return getMatchDetail(matchId, true, true);
    }

    private JsonNode getMatchDetail(String matchId, boolean secondKeyAllowed, boolean background) {
        return withBudget(background, RiotMatchBudget.Method.DETAIL, secondKeyAllowed && secondKeyEnabled(), (token, alternate) -> {
            JsonNode match = requestMatchDetail(matchId, token);
            if (match == null) {
                return null;
            }
            if (alternate) {
                return usePrimaryParticipantIds(match);
            }
            if (secondKeyEnabled()) {
                scheduleAliasLearning(matchId, match);
            }
            return match;
        });
    }

    /** 같은 경기를 키 2로 한 번 더 받아, 참가자 10명의 키 2 PUUID를 한꺼번에 저장해 둔다. */
    private void scheduleAliasLearning(String matchId, JsonNode primary) {
        List<Slot> slots = slots(primary);
        if (slots.size() == 10) {
            aliasLearner.execute(() -> learnAliases(matchId, slots));
        }
    }

    void learnAliases(String matchId, List<Slot> primary) {
        try {
            if (aliases.countAliased(primary.stream().map(Slot::puuid).toList()) == primary.size()) {
                return;
            }
            // 키 2 예산의 절반은 실제 상세 조회용으로 남긴다. 학습이 예산을 다 쓰면 키 2가 일을 못 한다.
            if (budget.recentUse(secondApiKey) >= budget.longLimit() / 2) {
                return;
            }
            budget.acquire(RiotMatchBudget.Method.DETAIL, List.of(secondApiKey));
            JsonNode second = requestMatchDetail(matchId, secondApiKey);
            if (second == null) {
                return;
            }
            List<Slot> other = slots(second);
            if (other.size() != primary.size()) {
                return;
            }
            // 참가자 순서와 경기 내용이 모두 같을 때만 같은 사람으로 본다. 하나라도 다르면 아무것도 저장하지 않는다.
            for (int i = 0; i < primary.size(); i++) {
                if (!primary.get(i).sameSlot(other.get(i)) || primary.get(i).puuid().equals(other.get(i).puuid())) {
                    return;
                }
            }
            for (int i = 0; i < primary.size(); i++) {
                aliases.bind(primary.get(i).puuid(), other.get(i).puuid());
            }
        } catch (RuntimeException skipped) {
            log.debug(logMessage("RiotMatchApiService.learnAliases", "키 2 PUUID 학습 건너뜀", skipped.toString()));
        }
    }

    private List<Slot> slots(JsonNode match) {
        List<Slot> slots = new ArrayList<>();
        for (JsonNode p : match.path("info").path("participants")) {
            String puuid = p.path("puuid").asText("");
            if (!puuid.isBlank()) {
                slots.add(new Slot(puuid, p.path("participantId").asInt(), p.path("teamId").asInt(),
                        p.path("championId").asInt(), p.path("kills").asInt(), p.path("deaths").asInt(),
                        p.path("assists").asInt(), p.path("riotIdGameName").asText("")));
            }
        }
        return slots;
    }

    record Slot(String puuid, int participantId, int teamId, int championId, int kills, int deaths, int assists,
                String riotIdGameName) {
        boolean sameSlot(Slot other) {
            return participantId == other.participantId && teamId == other.teamId && championId == other.championId
                    && kills == other.kills && deaths == other.deaths && assists == other.assists
                    && riotIdGameName.equals(other.riotIdGameName);
        }
    }

    private boolean secondKeyEnabled() {
        return matchFailoverEnabled && secondApiKey != null
                && !secondApiKey.isBlank() && !secondApiKey.equals(apiKey)
                && System.currentTimeMillis() >= secondKeyRejectedUntil;
    }

    private RiotApiFatalException authFailure(String token, HttpClientErrorException e) {
        if (token.equals(secondApiKey)) {
            secondKeyRejectedUntil = System.currentTimeMillis() + REJECTED_KEY_PAUSE_MS;
            log.warn(logMessage("RiotMatchApiService.authFailure", "키 2 거절됨, 10분 동안 키 1만 사용",
                    "status=" + e.getStatusCode() + " | 만료됐다면 새 키로 교체 필요"));
        }
        return new RiotApiFatalException("Riot API 인증 실패. status=" + e.getStatusCode(), e);
    }

    private <T> T withBudget(boolean background, RiotMatchBudget.Method method, boolean alternateAvailable,
                             BiFunction<String, Boolean, T> request) {
        List<String> credentials = alternateAvailable ? List.of(apiKey, secondApiKey) : List.of(apiKey);
        int selected = reserve(background, method, credentials);
        try {
            return request.apply(credentials.get(selected), selected == 1);
        } catch (RiotApiFatalException rejected) {
            if (selected != 1) {
                throw rejected;
            }
            reserve(background, method, List.of(apiKey));
            return request.apply(apiKey, false);
        } catch (RiotApiRateLimitException limited) {
            if (!alternateAvailable || selected != 0 || !limited.allowsAlternateCredential()) {
                throw limited;
            }
            reserve(background, method, List.of(secondApiKey));
            try {
                return request.apply(secondApiKey, true);
            } catch (RiotApiFatalException rejected) {
                throw limited;
            }
        }
    }

    private int reserve(boolean background, RiotMatchBudget.Method method, List<String> credentials) {
        return background
                ? budget.acquireBackground(RiotMatchBudget.Routing.ASIA, method, credentials)
                : budget.acquire(method, credentials);
    }

    /**
     * 키 2 응답의 참가자 번호가 비었거나 겹치면 저장하지 않고, 키 1이 풀릴 때까지 기다리게 한다.
     * 일반 오류로 던지면 작업이 몇 번 재시도하다 실패한다.
     */
    private RiotApiRateLimitException unmappedAlternate() {
        return new RiotApiRateLimitException("키 2 응답의 참가자 번호가 올바르지 않습니다. 키 1 한도가 풀리면 다시 시도합니다.",
                UNMAPPED_RETRY_SECONDS, false);
    }

    private JsonNode usePrimaryParticipantIds(JsonNode alternate) {
        var participants = alternate.path("info").path("participants");
        List<String> aliases = new ArrayList<>();
        participants.forEach(participant -> aliases.add(participant.path("puuid").asText()));
        if (aliases.size() != 10 || aliases.stream().anyMatch(String::isBlank)
                || aliases.stream().distinct().count() != aliases.size()) {
            throw unmappedAlternate();
        }

        List<Map.Entry<String, String>> identities = new NamedParameterJdbcTemplate(jdbcTemplate).query("""
                SELECT puuid2, puuid FROM summoner WHERE puuid2 IN (:aliases)
                """, Map.of("aliases", aliases),
                (row, rowNum) -> Map.entry(row.getString("puuid2"), row.getString("puuid")));
        Map<String, String> primary = new HashMap<>();
        identities.forEach(identity -> primary.put(identity.getKey(), identity.getValue()));
        for (int i = 0; i < participants.size(); i++) {
            ((ObjectNode) participants.get(i)).put("puuid", 
                    primary.getOrDefault(aliases.get(i), SummonerIdentityStore.PLACEHOLDER + aliases.get(i)));
        }
        return alternate;
    }

    private JsonNode requestMatchDetail(String matchId, String token) {
        String url = matchBaseUrl + "/lol/match/v5/matches/" + matchId;

        try {
            log.info(logMessage(
                    "RiotMatchApiService.getMatchDetail",
                    "매치 상세 요청",
                    "matchId=" + matchId
            ));

            ResponseEntity<String> response = restTemplate.exchange(
                    url,
                    HttpMethod.GET,
                    new HttpEntity<>(headers(token)),
                    String.class
            );

            JsonNode body = objectMapper.readTree(response.getBody());
            log.info(logMessage(
                    "RiotMatchApiService.getMatchDetail",
                    "매치 상세 성공",
                    "matchId=" + matchId
            ));
            return body;
        } catch (HttpClientErrorException.TooManyRequests e) {
            throw rateLimit(RiotMatchBudget.Method.DETAIL, token, "매치 상세 429", e);
        } catch (HttpClientErrorException.NotFound e) {
            log.warn(logMessage(
                    "RiotMatchApiService.getMatchDetail",
                    "매치 상세 없음",
                    "matchId=" + matchId
            ));
            return null;
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden e) {
            throw authFailure(token, e);
        } catch (HttpServerErrorException e) {
            throw new RiotApiRetryableException("Riot API 서버 오류. status=" + e.getStatusCode(), e);
        } catch (RestClientException e) {
            throw new RiotApiRetryableException("Riot API 연결 실패. reason=" + e.getMessage(), e);
        } catch (Exception e) {
            throw new RiotApiRetryableException("Riot 매치 상세 응답 처리 실패. reason=" + e.getMessage(), e);
        }
    }

    private RiotApiRateLimitException rateLimit(RiotMatchBudget.Method method, String token, String status,
                                                HttpClientErrorException.TooManyRequests e) {
        long retryAfterSeconds = retryAfterSeconds(e.getResponseHeaders());
        log.warn(logMessage(
                "RiotMatchApiService.rateLimit",
                status,
                "retryAfterSeconds=" + retryAfterSeconds
        ));
        HttpHeaders headers = e.getResponseHeaders();
        String scope = headers == null ? null : headers.getFirst("X-Rate-Limit-Type");
        boolean credentialScoped = budget.markLimited(method, token, scope, retryAfterSeconds);
        return new RiotApiRateLimitException(status, retryAfterSeconds, credentialScoped);
    }

    private long retryAfterSeconds(HttpHeaders headers) {
        if (headers != null) {
            String retryAfter = headers.getFirst("Retry-After");
            if (retryAfter != null && !retryAfter.isBlank()) {
                try {
                    return Math.max(1L, Math.min(Long.MAX_VALUE / 2000L, Long.parseLong(retryAfter)));
                } catch (NumberFormatException ignored) {
                    return 120L;
                }
            }
        }

        return 120L;
    }

    private HttpHeaders headers(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Riot-Token", token);
        return headers;
    }

    private String logMessage(String method, String status, String detail) {
        return WorkerLogSupport.log("Riot 매치 수집", method, status, detail);
    }
}
