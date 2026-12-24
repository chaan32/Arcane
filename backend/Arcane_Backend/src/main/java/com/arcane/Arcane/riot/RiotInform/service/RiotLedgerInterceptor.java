package com.arcane.Arcane.riot.RiotInform.service;

import com.arcane.Arcane.riot.RiotInform.service.RiotCallBudget.Method;
import com.arcane.Arcane.riot.RiotInform.service.RiotCallBudget.Routing;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.HttpClientErrorException;

import java.io.IOException;

/**
 * The backend's single gate to Riot: every request that carries an {@code X-Riot-Token} reserves a slot in the shared
 * ledger first, and a Riot 429 is written back to it. A full ledger is reported as a 429 with an
 * {@code application} scope, which the callers already treat like a real Riot limit (including the key 2 failover).
 */
public class RiotLedgerInterceptor implements ClientHttpRequestInterceptor {
    private final RiotCallBudget budget;

    public RiotLedgerInterceptor(RiotCallBudget budget) {
        this.budget = budget;
    }

    record Target(Routing routing, Method method) {
        static Target of(String path) {
            if (path == null) return null;
            if (path.contains("/lol/match/v5/matches/by-puuid/")) return new Target(Routing.ASIA, Method.IDS);
            if (path.contains("/lol/match/v5/matches/")) {
                return new Target(Routing.ASIA, path.endsWith("/timeline") ? Method.TIMELINE : Method.DETAIL);
            }
            if (path.contains("/riot/account/v1/")) return new Target(Routing.ASIA, Method.ACCOUNT);
            if (path.contains("/lol/summoner/v4/")) return new Target(Routing.KR, Method.SUMMONER);
            if (path.contains("/lol/league/v4/")) return new Target(Routing.KR, Method.LEAGUE);
            if (path.contains("/lol/champion-mastery/")) return new Target(Routing.KR, Method.MASTERY);
            return null;
        }
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        String token = request.getHeaders().getFirst("X-Riot-Token");
        Target target = Target.of(request.getURI().getPath());
        if (target == null || token == null || token.isBlank()) {
            return execution.execute(request, body);
        }

        String secondToken = request.getHeaders().getFirst("X-Riot-Token-2");
        if (secondToken != null && !secondToken.isBlank()) {
            return interceptSelected(request, body, execution, target, token, secondToken);
        }

        var admission = budget.admit(target.routing(), target.method(), token);
        if (!admission.allowed()) {
            var headers = new HttpHeaders();
            headers.set(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1L, (admission.waitMs() + 999L) / 1000L)));
            headers.set("X-Rate-Limit-Type", "application");
            throw HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "Riot 호출 한도 대기 중", headers,
                    new byte[0], null);
        }

        ClientHttpResponse response = execution.execute(request, body);
        if (response.getStatusCode().value() == 429) {
            // Only limits Riot itself labels are recorded: a bare 429 (for example from a proxy) must not stall every caller.
            String scope = response.getHeaders().getFirst("X-Rate-Limit-Type");
            if (scope != null && !scope.isBlank()) {
                budget.markLimited(target.routing(), target.method(), token, scope, retryAfter(response.getHeaders()));
            }
        }
        return response;
    }

    /**
     * The gateway picked the key, so nothing is reserved here. It reports the slot it used. Design 1 (read only):
     * the usage is written down once the response is back. Design 2: the gateway reserved it already.
     */
    private ClientHttpResponse interceptSelected(HttpRequest request, byte[] body, ClientHttpRequestExecution execution,
                                                 Target target, String token, String secondToken) throws IOException {
        ClientHttpResponse response = execution.execute(request, body);
        String used = "2".equals(response.getHeaders().getFirst("X-Arcane-Key-Slot")) ? secondToken : token;
        // Design 2: the gateway already charged the key in the same step it chose it, so nothing is written twice.
        if (response.getHeaders().getFirst("X-Arcane-Key-Reserved") == null) {
            budget.record(target.routing(), used);
        }
        if (response.getStatusCode().value() == 429) {
            String scope = response.getHeaders().getFirst("X-Rate-Limit-Type");
            if (scope != null && !scope.isBlank()) {
                budget.markLimited(target.routing(), target.method(), used, scope, retryAfter(response.getHeaders()));
            }
        }
        return response;
    }

    private static long retryAfter(HttpHeaders headers) {
        String value = headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (value != null && !value.isBlank()) {
            try {
                return Math.max(1L, Math.min(Long.MAX_VALUE / 2000L, Long.parseLong(value.trim())));
            } catch (NumberFormatException ignored) {
                return 120L;
            }
        }
        return 120L;
    }
}
