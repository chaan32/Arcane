package com.arcane.Arcane.common.WebSocket.Stomp;

import com.arcane.Arcane.common.Auth.jwt.JwtUtil;
import com.arcane.Arcane.common.Auth.jwt.JwtAuthorization;
import com.arcane.Arcane.web.Chat.repository.GuideChatRoomRepository;
import io.jsonwebtoken.JwtException;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

@Component
@RequiredArgsConstructor
public class StompJwtChannelInterceptor implements ChannelInterceptor {
    private static final String PERSONAL_ROOM_UPDATES = "/user/sub/chat/rooms";
    private static final Pattern ROOM_SUBSCRIPTION = Pattern.compile("/sub/chat/rooms/([1-9][0-9]{0,18})");
    private static final Pattern ADMIN_LOG_SUBSCRIPTION = Pattern.compile("/sub/admin/logs/(API|WORKER|GATEWAY)");
    private static final Pattern CHAT_COMMAND = Pattern.compile("/pub/chat/rooms/[1-9][0-9]{0,18}/(?:messages|read)");

    private final JwtUtil jwtUtil;
    private final GuideChatRoomRepository chatRooms;

    private final JwtAuthorization authorization;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        SimpMessageType type = SimpMessageHeaderAccessor.getMessageType(message.getHeaders());
        if (type == SimpMessageType.HEARTBEAT || type == SimpMessageType.DISCONNECT) {
            return message;
        }

        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            throw accessDenied();
        }

        switch (accessor.getCommand()) {
            case CONNECT, STOMP -> authenticate(accessor);
            case SUBSCRIBE -> authorizeSubscription(accessor);
            case SEND -> {
                requireLogin(accessor);
                String destination = accessor.getDestination();
                if (destination == null || !CHAT_COMMAND.matcher(destination).matches()) {
                    throw accessDenied();
                }
            }
            case UNSUBSCRIBE -> requireLogin(accessor);
            default -> throw accessDenied();
        }
        return message;
    }

    private void authenticate(StompHeaderAccessor accessor) {
        String authorization = accessor.getFirstNativeHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw invalidToken();
        }

        try {
            accessor.setUser(this.authorization.authenticate(jwtUtil.parseClaims(authorization.substring(7))));
        } catch (JwtException | IllegalArgumentException exception) {
            throw invalidToken();
        }
    }

    private void authorizeSubscription(StompHeaderAccessor accessor) {
        String loginId = requireLogin(accessor);
        String destination = accessor.getDestination();
        if (PERSONAL_ROOM_UPDATES.equals(destination)) {
            return;
        }

        if (destination == null) {
            throw accessDenied();
        }
        if (ADMIN_LOG_SUBSCRIPTION.matcher(destination).matches()) {
            Authentication authentication = (Authentication) accessor.getUser();
            if (authentication.getAuthorities().stream()
                    .noneMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()))) {
                throw accessDenied();
            }
            return;
        }
        var room = ROOM_SUBSCRIPTION.matcher(destination);
        if (!room.matches()) {
            throw accessDenied();
        }

        long roomId;
        try {
            roomId = Long.parseLong(room.group(1));
        } catch (NumberFormatException invalidRoomId) {
            throw accessDenied();
        }
        if (!chatRooms.hasParticipant(roomId, loginId)) {
            throw accessDenied();
        }
    }

    private String requireLogin(StompHeaderAccessor accessor) {
        if (accessor.getUser() instanceof Authentication authentication
                && !(authentication instanceof AnonymousAuthenticationToken)
                && authentication.isAuthenticated()
                && authentication.getName() != null
                && !authentication.getName().isBlank()) {
            authorization.requireCurrent(authentication);
            return authentication.getName();
        }
        throw accessDenied();
    }

    private AccessDeniedException accessDenied() {
        return new AccessDeniedException("WebSocket 요청에 대한 접근 권한이 없습니다.");
    }

    private BadCredentialsException invalidToken() {
        return new BadCredentialsException("WebSocket 인증 정보가 올바르지 않습니다.");
    }
}
