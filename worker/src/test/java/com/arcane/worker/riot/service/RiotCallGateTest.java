package com.arcane.worker.riot.service;

import com.arcane.worker.exception.fail.RiotApiRateLimitException;
import com.arcane.worker.exception.fail.RiotApiRetryableException;
import com.arcane.worker.exception.fail.TooManyRequestFail;
import com.arcane.worker.riot.service.RiotMatchBudget.Method;
import com.arcane.worker.riot.service.RiotMatchBudget.Routing;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RiotCallGateTest {
    private final RiotMatchBudget budget = mock(RiotMatchBudget.class);
    private final RiotCallGate gate = new RiotCallGate(budget);

    @Test
    void admitReservesOneSlotOnTheRoutingLedger() {
        gate.admit(Routing.KR, Method.LEAGUE, "token");
        verify(budget).acquireBackground(Routing.KR, Method.LEAGUE, List.of("token"));
    }

    @Test
    void anEmptyLedgerBecomesTooManyRequest() {
        when(budget.acquireBackground(any(Routing.class), any(Method.class), any()))
                .thenThrow(new RiotApiRateLimitException("full", 7, false));
        assertThatThrownBy(() -> gate.admit(Routing.ASIA, Method.ACCOUNT, "token"))
                .isInstanceOf(TooManyRequestFail.class)
                .hasMessageContaining("retryAfterSeconds=7");
    }

    @Test
    void anUnavailableLedgerLetsTheCallThrough() {
        when(budget.acquireBackground(any(Routing.class), any(Method.class), any()))
                .thenThrow(new RiotApiRetryableException("redis down", null));
        assertThatCode(() -> gate.admit(Routing.ASIA, Method.ACCOUNT, "token")).doesNotThrowAnyException();
    }

    @Test
    void aRiot429IsRecordedWithItsScopeAndRetryAfter() {
        var headers = new HttpHeaders();
        headers.set("X-Rate-Limit-Type", "application");
        headers.set("Retry-After", "9");
        var e = HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "429", headers, new byte[0], null)
                instanceof HttpClientErrorException.TooManyRequests tooMany ? tooMany : null;
        assertThat(e).isNotNull();

        gate.limited(Routing.KR, Method.SUMMONER, "token", e);

        verify(budget).markLimited(eq(Routing.KR), eq(Method.SUMMONER), eq("token"), eq("application"), eq(9L));
    }

    @Test
    void aMissingRetryAfterDefaultsToTwoMinutes() {
        var e = (HttpClientErrorException.TooManyRequests) HttpClientErrorException.create(
                HttpStatus.TOO_MANY_REQUESTS, "429", new HttpHeaders(), new byte[0], null);
        gate.limited(Routing.KR, Method.LEAGUE, "token", e);
        verify(budget).markLimited(eq(Routing.KR), eq(Method.LEAGUE), eq("token"), eq(null), eq(120L));
    }
}
