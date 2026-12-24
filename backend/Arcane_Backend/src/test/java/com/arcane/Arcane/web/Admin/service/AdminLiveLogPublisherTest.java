package com.arcane.Arcane.web.Admin.service;

import com.arcane.Arcane.web.Admin.service.AdminDashboardService.LogServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpSession;
import org.springframework.messaging.simp.user.SimpSubscription;
import org.springframework.messaging.simp.user.SimpSubscriptionMatcher;
import org.springframework.messaging.simp.user.SimpUserRegistry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class AdminLiveLogPublisherTest {
    @TempDir Path dir;

    @Test
    void onlyPublishesChangedTailsToSubscribedServerAndNewSubscribers() throws IOException {
        String topic = "/sub/admin/logs/WORKER";
        Path worker = Files.writeString(dir.resolve("arcane-worker-log.log"), "first\n");
        var dashboard = mock(AdminDashboardService.class);
        var registry = mock(SimpUserRegistry.class);
        var messaging = mock(SimpMessagingTemplate.class);
        var subscription = mock(SimpSubscription.class);
        var session = mock(SimpSession.class);
        when(subscription.getId()).thenReturn("sub-1");
        when(subscription.getDestination()).thenReturn(topic);
        when(subscription.getSession()).thenReturn(session);
        when(session.getId()).thenReturn("session");
        when(registry.findSubscriptions(any())).thenAnswer(call -> {
            SimpSubscriptionMatcher matcher = call.getArgument(0);
            return matcher.match(subscription) ? Set.of(subscription) : Set.of();
        });
        when(dashboard.currentLogFile(LogServer.WORKER)).thenReturn(Optional.of(worker));

        var publisher = new AdminLiveLogPublisher(dashboard, registry, messaging);
        publisher.publishChangedLogs();
        publisher.publishChangedLogs();
        Files.writeString(worker, "둘째\n미완료", StandardOpenOption.APPEND);
        publisher.publishChangedLogs();
        when(session.getId()).thenReturn("reconnected-session");
        publisher.publishChangedLogs();

        verify(dashboard, times(4)).currentLogFile(LogServer.WORKER);
        verifyNoMoreInteractions(dashboard);
        var tails = org.mockito.ArgumentCaptor.forClass(AdminLiveLogPublisher.LogTail.class);
        verify(messaging, times(3)).convertAndSend(eq(topic), tails.capture());
        verifyNoMoreInteractions(messaging);
        assertThat(tails.getAllValues()).allSatisfy(tail ->
                assertThat(tail.fileName()).isEqualTo("arcane-worker-log.log"));
        assertThat(tails.getAllValues().getLast().lines()).containsExactly("first", "둘째");
    }

    @Test
    void boundsReadAndDoesNotEmitIncompleteLines() throws IOException {
        Path file = Files.writeString(dir.resolve("large.log"),
                "x".repeat(40_000) + "\n" + "complete\n".repeat(300) + "unfinished");

        assertThat(AdminLiveLogPublisher.readTail(file)).hasSize(200).containsOnly("complete");
    }
}
