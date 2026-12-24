package com.arcane.worker.riot.service;

import com.arcane.worker.exception.fail.RiotApiRateLimitException;
import com.arcane.worker.exception.fail.RiotApiRetryableException;
import com.arcane.worker.exception.fail.TooManyRequestFail;
import com.arcane.worker.riot.service.RiotMatchBudget.Method;
import com.arcane.worker.riot.service.RiotMatchBudget.Routing;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;

import java.util.List;

/**
 * Gate for Riot calls that are not Match-v5: reserves a slot in the shared Redis ledger before the call
 * and records Riot's own 429 afterwards, so these calls count against the same per-key limit.
 * Only the ranking job uses it, so it reserves as background work and leaves room for user refreshes.
 */
@Component
@RequiredArgsConstructor
@Slf4j
class RiotCallGate {
    private final RiotMatchBudget budget;

    /** Reserves one request. Throws {@link TooManyRequestFail} when the ledger has no room. */
    void admit(Routing routing, Method method, String token) {
        try {
            budget.acquireBackground(routing, method, List.of(token));
        } catch (RiotApiRateLimitException blocked) {
            throw new TooManyRequestFail("Riot 호출 한도 대기 중 | routing=" + routing + " | method=" + method
                    + " | retryAfterSeconds=" + blocked.getRetryAfterSeconds());
        } catch (RiotApiRetryableException unavailable) {
            // Without Redis these calls ran unthrottled before the ledger existed; keep that instead of failing them.
            log.warn("Riot 호출 장부를 확인하지 못해 제한 없이 진행합니다. routing={} method={}", routing, method);
        }
    }

    /** Records a 429 that Riot returned so every other caller of this key backs off too. */
    void limited(Routing routing, Method method, String token, HttpClientErrorException.TooManyRequests e) {
        HttpHeaders headers = e.getResponseHeaders();
        String scope = headers == null ? null : headers.getFirst("X-Rate-Limit-Type");
        try {
            budget.markLimited(routing, method, token, scope, retryAfterSeconds(headers));
        } catch (RiotApiRetryableException unavailable) {
            log.warn("Riot 429 대기 상태를 기록하지 못했습니다. routing={} method={}", routing, method);
        }
    }

    private static long retryAfterSeconds(HttpHeaders headers) {
        String value = headers == null ? null : headers.getFirst("Retry-After");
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
