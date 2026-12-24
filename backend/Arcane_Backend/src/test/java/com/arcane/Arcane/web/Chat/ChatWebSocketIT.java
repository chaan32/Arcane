package com.arcane.Arcane.web.Chat;

import com.arcane.Arcane.common.Auth.jwt.JwtUtil;
import com.arcane.Arcane.riot.Data.Champion.repository.ChampionRepository;
import com.arcane.Arcane.riot.Data.ChampionInitializer;
import com.arcane.Arcane.web.Chat.domain.GuideChatRoom;
import com.arcane.Arcane.web.Chat.repository.GuideChatRoomRepository;
import com.arcane.Arcane.web.Guide.domain.Guide;
import com.arcane.Arcane.web.Guide.repository.GuideRepository;
import com.arcane.Arcane.web.User.domain.Role;
import com.arcane.Arcane.web.User.domain.User;
import com.arcane.Arcane.web.User.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import com.arcane.Arcane.riot.Data.Champion.Champion;
import com.arcane.Arcane.web.Chat.repository.GuideChatMessageRepository;
import com.arcane.Arcane.web.Chat.domain.GuideChatMessage;
import com.arcane.Arcane.web.Chat.service.GuideChatService;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.*;
import java.util.ArrayList;
import java.util.List;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.broker.SimpleBrokerMessageHandler;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@EnabledIfEnvironmentVariable(named = "ARCANE_TEST_ISOLATED_DB", matches = "arcane_verify_[a-z0-9]+")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1",
        "jwt.password=again",
        "spring.datasource.url=jdbc:mysql://localhost:3307/${ARCANE_TEST_ISOLATED_DB}",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "management.server.port=0",
        "spring.kafka.listener.auto-startup=false",
        "spring.kafka.admin.auto-create=false"
})
class ChatWebSocketIT {
    @LocalServerPort int port;

    @Autowired JwtUtil jwt;
    @Autowired GuideChatMessageRepository messages;
    @Autowired GuideChatService chat;
    @Autowired TestRestTemplate http;

    @BeforeEach void seedChampion() {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(System.getenv("ARCANE_TEST_ISOLATED_DB"));
        if (!champions.existsById(86L)) champions.saveAndFlush(Champion.builder().id(86L).nameEn("Garen").build());
    }
    @Autowired UserRepository users;
    @Autowired GuideRepository guides;
    @Autowired ChampionRepository champions;
    @Autowired GuideChatRoomRepository rooms;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired SimpleBrokerMessageHandler broker;
    @Autowired com.arcane.Arcane.web.Admin.service.AdminDashboardService adminDashboard;

    @MockitoBean ChampionInitializer championInitializer;
    @MockitoBean com.arcane.Arcane.riot.Ranker.Sheduler.RankerScheduler rankerScheduler;
    @MockitoBean com.arcane.Arcane.riot.AdditionalData.service.AdditionalDataService additionalDataService;

    @Test
    void twoParticipantsReceiveMessagesPersonalUpdatesAndReadReceipts() throws Exception {
        assertThat(jdbc.queryForObject("SELECT DATABASE()", String.class)).isEqualTo(System.getenv("ARCANE_TEST_ISOLATED_DB"));
        String suffix = UUID.randomUUID().toString();
        User author = createUser("author-" + suffix);
        User reader = createUser("reader-" + suffix);
        Guide guide = guides.save(Guide.builder().title("WebSocket verification")
                .champion(champions.findById(86L).orElseThrow()).author(author).build());
        GuideChatRoom room = rooms.save(GuideChatRoom.of(guide, reader));
        List<GuideChatMessage> oldHistory=new ArrayList<>();
        for(int i=0;i<120;i++) oldHistory.add(GuideChatMessage.of(room,reader,"older-"+i));
        messages.saveAllAndFlush(oldHistory);
        String roomTopic = "/sub/chat/rooms/" + room.getId();
        String commandPath = "/pub/chat/rooms/" + room.getId();
        var client = new WebSocketStompClient(new StandardWebSocketClient());
        var converter = new MappingJackson2MessageConverter();
        converter.setObjectMapper(mapper);
        client.setMessageConverter(converter);
        StompSession authorSession = null;
        StompSession readerSession = null;

        try {
            assertThat(rooms.hasParticipant(room.getId(), author.getLoginId())).isTrue();
            assertThat(rooms.hasParticipant(room.getId(), reader.getLoginId())).isTrue();
            assertThat(rooms.hasParticipant(room.getId(), "outsider")).isFalse();

            authorSession = connect(client, author);
            readerSession = connect(client, reader);
            BlockingQueue<JsonNode> personalUpdates = subscribe(authorSession, "/user/sub/chat/rooms");
            BlockingQueue<JsonNode> authorMessages = subscribe(authorSession, roomTopic);
            BlockingQueue<JsonNode> readerMessages = subscribe(readerSession, roomTopic);
            await().atMost(Duration.ofSeconds(5)).until(() -> subscriberCount(roomTopic) == 2);

            readerSession.send(commandPath + "/messages", Map.of("content", "검증 메시지"));
            JsonNode sentMessage = receive(authorMessages);
            assertThat(sentMessage.path("content").asText()).isEqualTo("검증 메시지");
            assertThat(receive(readerMessages).path("content").asText()).isEqualTo("검증 메시지");
            JsonNode summary = receive(personalUpdates);
            assertThat(summary.path("id").asLong()).isEqualTo(room.getId());
            assertThat(summary.path("messages").size()).isEqualTo(1);

            authorSession.send(commandPath + "/read", Map.of("throughMessageId", sentMessage.path("id").asLong()));
            JsonNode receipt = receive(readerMessages);
            assertThat(receipt.path("type").asText()).isEqualTo("read");
            assertThat(receipt.has("messages")).isFalse();
            assertThat(receipt.path("throughMessageId").asLong()).isEqualTo(sentMessage.path("id").asLong());
            assertThat(receive(authorMessages).path("type").asText()).isEqualTo("read");
            receive(personalUpdates);
            author.revokeTokens();
            users.saveAndFlush(author);
            readerSession.send(commandPath + "/messages", Map.of("content", "폐기 후 검증"));
            assertThat(receive(readerMessages).path("content").asText()).isEqualTo("폐기 후 검증");
            assertThat(authorMessages.poll(1, TimeUnit.SECONDS)).as("revoked recipient receives no new message").isNull();
            assertThat(personalUpdates.poll(1, TimeUnit.SECONDS)).as("revoked recipient receives no room update").isNull();
        } finally {
            if (authorSession != null && authorSession.isConnected()) authorSession.disconnect();
            if (readerSession != null && readerSession.isConnected()) readerSession.disconnect();
            client.stop();
            jdbc.update("DELETE FROM guide_chat_message WHERE room_id = ?", room.getId());
            rooms.deleteById(room.getId());
            guides.deleteById(guide.getId());
            users.deleteById(author.getId());
            users.deleteById(reader.getId());
        }
    }

    @Test
    void pagesAreBoundedWithoutDuplicatesAndReadDoesNotIncludeLaterMessages() {
        User author=createUser("page-author-"+UUID.randomUUID()), reader=createUser("page-reader-"+UUID.randomUUID());
        Guide guide=guides.save(Guide.builder().title("pagination").author(author).champion(champions.findById(86L).orElseThrow()).build());
        GuideChatRoom room=rooms.save(GuideChatRoom.of(guide,reader));
        List<GuideChatMessage> history=new ArrayList<>();
        for(int i=0;i<123;i++) history.add(GuideChatMessage.of(room,reader,"message-"+i));
        messages.saveAllAndFlush(history);
        var headers=new HttpHeaders(); headers.setBearerAuth(jwt.createToken(author.getLoginId(),Role.USER));
        var request=new HttpEntity<>(headers);
        String url="/api/v1/chat/rooms/"+room.getId();
        var first=http.exchange(url,HttpMethod.GET,request,JsonNode.class);
        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode page=first.getBody(); assertThat(page.path("messages").size()).isEqualTo(50);
        assertThat(page.path("hasMore").asBoolean()).isTrue();
        long boundary=page.path("messages").get(49).path("id").asLong();
        GuideChatMessage later=messages.saveAndFlush(GuideChatMessage.of(room,reader,"arrived after page"));
        List<Long> ids=new ArrayList<>();
        while(true) {
            page.path("messages").forEach(m -> ids.add(m.path("id").asLong()));
            if(!page.path("hasMore").asBoolean()) break;
            page=http.exchange(url+"?beforeId="+page.path("nextBeforeId").asLong(),HttpMethod.GET,request,JsonNode.class).getBody();
            assertThat(page.path("messages").size()).isLessThanOrEqualTo(50);
        }
        assertThat(ids).hasSize(123).doesNotHaveDuplicates().doesNotContain(later.getId());
        var receipt=chat.readRoom(room.getId(),author.getLoginId(),boundary);
        assertThat(receipt.unreadCount()).isEqualTo(1);
        assertThat(messages.findById(later.getId()).orElseThrow().isRead()).isFalse();
        assertThatThrownBy(() -> chat.readRoom(room.getId(),author.getLoginId(),Long.MAX_VALUE))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(chat.readRoom(room.getId(),author.getLoginId(),boundary).unreadCount()).isEqualTo(1);
        assertThat(http.exchange(url+"?size=101",HttpMethod.GET,request,JsonNode.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        User outsider=createUser("page-outsider-"+UUID.randomUUID());
        headers.setBearerAuth(jwt.createToken(outsider.getLoginId(),Role.USER));
        assertThat(http.exchange(url,HttpMethod.GET,new HttpEntity<>(headers),String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @ValueSource(strings={"foreign-subscription", "direct-sub-send"})
    void rejectsUnauthorizedFramesOnRealWebSocket(String action) throws Exception {
        User author=createUser("secure-author-"+UUID.randomUUID()), reader=createUser("secure-reader-"+UUID.randomUUID());
        User outsider=createUser("secure-outsider-"+UUID.randomUUID());
        Guide guide=guides.save(Guide.builder().title("authorization").author(author).champion(champions.findById(86L).orElseThrow()).build());
        GuideChatRoom room=rooms.save(GuideChatRoom.of(guide,reader));
        String topic="/sub/chat/rooms/"+room.getId();
        var client=new WebSocketStompClient(new StandardWebSocketClient());
        var converter=new MappingJackson2MessageConverter(); converter.setObjectMapper(mapper); client.setMessageConverter(new org.springframework.messaging.converter.CompositeMessageConverter(List.of(new org.springframework.messaging.converter.ByteArrayMessageConverter(),converter)));
        StompSession participant=null, attacker=null;
        try {
            participant=connect(client,author);
            var received=subscribe(participant,topic);
            await().atMost(Duration.ofSeconds(5)).until(() -> subscriberCount(topic)==1);
            BlockingQueue<String> errors=new LinkedBlockingQueue<>();
            var headers=new StompHeaders();
            // Even a room participant may not bypass application handling by publishing to /sub.
            User actor=action.equals("direct-sub-send") ? reader : outsider;
            headers.add("Authorization","Bearer "+jwt.createToken(actor.getLoginId(),Role.USER));
            attacker=client.connectAsync("ws://127.0.0.1:"+port+"/ws/chat",new WebSocketHttpHeaders(),headers,
                new StompSessionHandlerAdapter() {
                    @Override public Type getPayloadType(StompHeaders h) { return byte[].class; }
                    @Override public void handleFrame(StompHeaders h,Object payload) {
                        errors.add(h.getFirst("message")+" "+(payload == null ? "" : new String((byte[])payload,StandardCharsets.UTF_8)));
                    }
                }).get(5,TimeUnit.SECONDS);
            BlockingQueue<JsonNode> leaked=new LinkedBlockingQueue<>();
            if(action.equals("foreign-subscription")) leaked=subscribe(attacker,topic);
            else attacker.send(topic,Map.of("content","forged"));
            assertThat(errors.poll(5,TimeUnit.SECONDS)).as("unauthorized STOMP frame rejected").isNotNull();
            assertThat(subscriberCount(topic)).isEqualTo(1);
            assertThat(received.poll(300,TimeUnit.MILLISECONDS)).isNull();
            participant.send("/pub/chat/rooms/"+room.getId()+"/messages",Map.of("content","legitimate"));
            assertThat(receive(received).path("content").asText()).isEqualTo("legitimate");
            assertThat(leaked.poll(300,TimeUnit.MILLISECONDS)).isNull();
            assertThat(jdbc.queryForObject("select count(*) from guide_chat_message where room_id=? and content='forged'",Long.class,room.getId())).isZero();
        } finally {
            if(attacker!=null && attacker.isConnected()) attacker.disconnect();
            if(participant!=null && participant.isConnected()) participant.disconnect();
            client.stop();
        }
    }

    @Test
    void deliversNewWorkerLogLinesOverTheAuthenticatedStompConnection(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path logDir
    ) throws Exception {
        var workerLog = java.nio.file.Files.writeString(logDir.resolve("arcane-worker-log.log"), "first line\n");
        var previousDir = org.springframework.test.util.ReflectionTestUtils.getField(adminDashboard, "workerLogDir");
        org.springframework.test.util.ReflectionTestUtils.setField(adminDashboard, "workerLogDir", logDir.toString());

        var admin = createUser("log-admin-" + UUID.randomUUID());
        admin.updateRole(Role.ADMIN);
        admin = users.saveAndFlush(admin);
        var headers = new StompHeaders();
        headers.add("Authorization", "Bearer " + jwt.createToken(admin));
        var client = new WebSocketStompClient(new StandardWebSocketClient());
        client.setMessageConverter(new MappingJackson2MessageConverter());

        StompSession session = null;
        try {
            session = client.connectAsync("ws://127.0.0.1:" + port + "/ws/chat", new WebSocketHttpHeaders(),
                    headers, new StompSessionHandlerAdapter() {}).get(5, TimeUnit.SECONDS);
            var messages = subscribe(session, "/sub/admin/logs/WORKER");
            var first = receive(messages);
            assertThat(first.path("fileName").asText()).isEqualTo("arcane-worker-log.log");
            assertThat(first.path("lines").get(0).asText()).isEqualTo("first line");

            java.nio.file.Files.writeString(workerLog, "new worker line\n", java.nio.file.StandardOpenOption.APPEND);
            var updated = receive(messages);
            assertThat(updated.path("lines").get(1).asText()).isEqualTo("new worker line");
        } finally {
            if (session != null && session.isConnected()) session.disconnect();
            client.stop();
            org.springframework.test.util.ReflectionTestUtils.setField(adminDashboard, "workerLogDir", previousDir);
        }
    }

    private User createUser(String loginId) {
        return users.save(User.builder().loginId(loginId).loginPw(User.OAUTH_PASSWORD_PLACEHOLDER)
                .nickName("검증 사용자" + UUID.randomUUID().toString().substring(0, 8)).build());
    }

    private StompSession connect(WebSocketStompClient client, User user) throws Exception {
        var headers = new StompHeaders();
        headers.add("Authorization", "Bearer " + jwt.createToken(user.getLoginId(), Role.USER));
        return client.connectAsync("ws://127.0.0.1:" + port + "/ws/chat", new WebSocketHttpHeaders(),
                        headers, new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS);
    }

    private BlockingQueue<JsonNode> subscribe(StompSession session, String destination) {
        BlockingQueue<JsonNode> messages = new LinkedBlockingQueue<>();
        session.subscribe(destination, new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return JsonNode.class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                messages.add((JsonNode) payload);
            }
        });
        return messages;
    }

    private JsonNode receive(BlockingQueue<JsonNode> messages) throws InterruptedException {
        JsonNode payload = messages.poll(5, TimeUnit.SECONDS);
        assertThat(payload).as("an authorized WebSocket message").isNotNull();
        return payload;
    }

    private int subscriberCount(String destination) {
        var headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        headers.setDestination(destination);
        return broker.getSubscriptionRegistry()
                .findSubscriptions(MessageBuilder.createMessage(new byte[0], headers.getMessageHeaders())).size();
    }
}
