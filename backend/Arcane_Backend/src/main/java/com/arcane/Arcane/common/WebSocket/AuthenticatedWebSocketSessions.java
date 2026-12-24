package com.arcane.Arcane.common.WebSocket;

import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;
import java.util.concurrent.ConcurrentHashMap;

/** Tracks the recipient's authentication, never the sender's message headers. */
@Component
public class AuthenticatedWebSocketSessions {
    private final ConcurrentHashMap<String, Authentication> sessions = new ConcurrentHashMap<>();

    @EventListener
    public void connected(SessionConnectedEvent event) {
        String sessionId = SimpMessageHeaderAccessor.getSessionId(event.getMessage().getHeaders());
        if (sessionId != null && event.getUser() instanceof Authentication authentication) {
            sessions.put(sessionId, authentication);
        }
    }

    @EventListener
    public void disconnected(SessionDisconnectEvent event) {
        sessions.remove(event.getSessionId());
    }

    public Authentication find(String sessionId) {
        return sessionId == null ? null : sessions.get(sessionId);
    }
}
