package com.arcane.Arcane.common.WebSocket.Stomp;

import com.arcane.Arcane.common.Auth.jwt.JwtUtil;
import com.arcane.Arcane.common.Auth.jwt.JwtAuthorization;
import com.arcane.Arcane.web.Chat.repository.GuideChatRoomRepository;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.security.Principal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StompJwtChannelInterceptorTest {
    private final JwtUtil jwt = mock(JwtUtil.class);
    private final GuideChatRoomRepository rooms = mock(GuideChatRoomRepository.class);
    private final MessageChannel channel = mock(MessageChannel.class);
    private final JwtAuthorization authorization = mock(JwtAuthorization.class);
    private final StompJwtChannelInterceptor interceptor = new StompJwtChannelInterceptor(jwt, rooms, authorization);


    @Test
    void connectsWithTheVerifiedPrincipal() {
        var connect = StompHeaderAccessor.create(StompCommand.CONNECT);
        connect.setNativeHeader("Authorization", "Bearer fixture-token");
        when(jwt.parseClaims("fixture-token")).thenReturn(Jwts.claims(Map.of(
                "loginId", "participant", "role", "USER", "dont", "fixture-passphrase"
        )));

        when(authorization.authenticate(jwt.parseClaims("fixture-token")))
                .thenReturn((org.springframework.security.core.Authentication) authenticated("participant"));
        interceptor.preSend(message(connect), channel);

        assertThat(connect.getUser().getName()).isEqualTo("participant");
    }

    @Test
    void rejectsConnectingWithoutAToken() {
        var connect = StompHeaderAccessor.create(StompCommand.CONNECT);

        assertThatThrownBy(() -> interceptor.preSend(message(connect), channel))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void allowsRoomParticipantsAndDeniesNonParticipants() {
        when(rooms.hasParticipant(42L, "participant")).thenReturn(true);

        var subscribed = frame(StompCommand.SUBSCRIBE, "/sub/chat/rooms/42", authenticated("participant"));
        assertThat(interceptor.preSend(subscribed, channel)).isSameAs(subscribed);

        var outsideRoom = frame(StompCommand.SUBSCRIBE, "/sub/chat/rooms/42", authenticated("non-participant"));
        assertThatThrownBy(() -> interceptor.preSend(outsideRoom, channel)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void personalRoomUpdatesRequireAuthenticationWithoutARoomLookup() {
        var subscribed = frame(StompCommand.SUBSCRIBE, "/user/sub/chat/rooms", authenticated("participant"));
        assertThat(interceptor.preSend(subscribed, channel)).isSameAs(subscribed);

        var anonymous = frame(StompCommand.SUBSCRIBE, "/user/sub/chat/rooms", null);
        assertThatThrownBy(() -> interceptor.preSend(anonymous, channel)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(rooms);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/queue/chat", "/user/sub/chat/rooms/42", "/sub/chat/rooms/0", "/sub/chat/rooms/9223372036854775808"})
    void rejectsSubscriptionsOutsideTheAllowedDestinations(String destination) {
        var subscribe = frame(StompCommand.SUBSCRIBE, destination, authenticated("participant"));
        assertThatThrownBy(() -> interceptor.preSend(subscribe, channel)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(rooms);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/sub/chat/rooms/42", "/queue/chat", "/user/sub/chat/rooms", "/pub/unknown"})
    void deniesClientSendsOutsideApplicationChatCommands(String destination) {
        var send = frame(StompCommand.SEND, destination, authenticated("participant"));
        assertThatThrownBy(() -> interceptor.preSend(send, channel)).isInstanceOf(AccessDeniedException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"API", "WORKER", "GATEWAY"})
    void onlyAdminsCanSubscribeAndClientsCannotSendToAdminLogStreams(String server) {
        String destination = "/sub/admin/logs/" + server;
        Principal admin = new UsernamePasswordAuthenticationToken(
                "admin", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));

        var subscription = frame(StompCommand.SUBSCRIBE, destination, admin);
        assertThat(interceptor.preSend(subscription, channel)).isSameAs(subscription);
        assertThatThrownBy(() -> interceptor.preSend(
                frame(StompCommand.SUBSCRIBE, destination, authenticated("member")), channel))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.SUBSCRIBE, destination, null), channel))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> interceptor.preSend(frame(StompCommand.SEND, destination, admin), channel))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(rooms);
    }

    @Test
    void keepsNormalPublishReadAndHeartbeatWorking() {
        for (String action : List.of("messages", "read")) {
            var send = frame(StompCommand.SEND, "/pub/chat/rooms/42/" + action, authenticated("participant"));
            assertThat(interceptor.preSend(send, channel)).isSameAs(send);
        }

        var heartbeat = message(StompHeaderAccessor.createForHeartbeat());
        assertThat(interceptor.preSend(heartbeat, channel)).isSameAs(heartbeat);
    }

    private Principal authenticated(String loginId) {
        return new UsernamePasswordAuthenticationToken(loginId, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
    }

    private Message<byte[]> frame(StompCommand command, String destination, Principal principal) {
        var headers = StompHeaderAccessor.create(command);
        headers.setDestination(destination);
        headers.setUser(principal);
        return message(headers);
    }

    private Message<byte[]> message(StompHeaderAccessor headers) {
        headers.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders());
    }
}
