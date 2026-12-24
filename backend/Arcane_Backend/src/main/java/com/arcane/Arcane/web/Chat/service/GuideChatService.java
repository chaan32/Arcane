package com.arcane.Arcane.web.Chat.service;

import com.arcane.Arcane.common.Exception.Normal.CannotFoundGuide;
import com.arcane.Arcane.common.Logging.ApiLogSupport;
import com.arcane.Arcane.web.Chat.domain.GuideChatMessage;
import com.arcane.Arcane.web.Chat.domain.GuideChatRoom;
import com.arcane.Arcane.web.Chat.dto.GuideChatDto;
import com.arcane.Arcane.web.Chat.repository.GuideChatMessageRepository;
import com.arcane.Arcane.web.Chat.repository.GuideChatRoomRepository;
import com.arcane.Arcane.web.Guide.domain.Guide;
import com.arcane.Arcane.web.Guide.repository.GuideRepository;
import com.arcane.Arcane.web.User.domain.User;
import com.arcane.Arcane.web.User.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import org.springframework.data.domain.PageRequest;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
@Slf4j
public class GuideChatService {
    private final GuideChatRoomRepository roomRepository;
    private final GuideChatMessageRepository messageRepository;
    private final GuideRepository guideRepository;
    private final UserService userService;

    public record SocketMessageResult(
            GuideChatDto.MessageResponse message,
            Map<String, GuideChatDto.RoomResponse> userRooms,
            List<String> participantLoginIds
    ) {
    }

    @Transactional(readOnly = true)
    public List<GuideChatDto.RoomResponse> findMyRooms(String loginId) {
        User me = userService.getCurrentUser(loginId);
        List<GuideChatRoom> visibleRooms = roomRepository.findByAuthorOrReaderOrderByUpdatedAtDesc(me, me)
                .stream().filter(room -> room.isVisibleTo(me)).toList();
        if (visibleRooms.isEmpty()) {
            return List.of();
        }

        List<Long> roomIds = visibleRooms.stream().map(GuideChatRoom::getId).toList();
        Map<Long, GuideChatMessage> messagesByRoom = messageRepository.findLatestByRoomIds(roomIds)
                .stream().collect(Collectors.toMap(message -> message.getRoom().getId(), message -> message));
        Map<Long, Long> unreadByRoom = messageRepository.countUnreadByRoomIds(roomIds, me)
                .stream().collect(Collectors.toMap(GuideChatMessageRepository.UnreadCount::getRoomId,
                        GuideChatMessageRepository.UnreadCount::getUnreadCount));
        List<GuideChatDto.RoomResponse> rooms = visibleRooms.stream()
                .filter(room -> messagesByRoom.containsKey(room.getId()))
                .map(room -> GuideChatDto.RoomResponse.summary(room, messagesByRoom.get(room.getId()),
                        unreadByRoom.getOrDefault(room.getId(), 0L)))
                .toList();
        log.info(
                ApiLogSupport.BUSINESS_FLOW,
                "chat",
                "findRooms",
                "SUCCESS",
                "userId=" + me.getId() + ", roomCount=" + rooms.size()
        );
        return rooms;
    }

    @Transactional(readOnly = true)
    public GuideChatDto.RoomResponse findRoom(Long roomId, String loginId) {
        return findRoom(roomId, loginId, null, 50);
    }

    @Transactional(readOnly = true)
    public GuideChatDto.RoomResponse findRoom(Long roomId, String loginId, Long beforeId, int size) {
        if (size < 1 || size > 100 || (beforeId != null && beforeId <= 0)) {
            throw new IllegalArgumentException("조회 개수는 1~100, 커서는 양수여야 합니다.");
        }
        User me = userService.getCurrentUser(loginId);
        GuideChatRoom room = roomRepository.findById(roomId)
                .orElseThrow(() -> new IllegalArgumentException("채팅방을 찾을 수 없습니다."));
        if (!room.hasParticipant(me)) {
            throw new AccessDeniedException("이 채팅방을 조회할 수 없습니다.");
        }
        return page(room, me, beforeId, size);
    }

    public GuideChatDto.RoomResponse openGuideRoom(Long guideId, String loginId) throws CannotFoundGuide {
        User me = userService.getCurrentUser(loginId);
        Guide guide = guideRepository.findById(guideId)
                .orElseThrow(() -> new CannotFoundGuide("해당 공략 정보를 찾을 수 없습니다."));

        GuideChatRoom room = roomRepository.findByGuideAndReader(guide, me)
                .orElseGet(() -> {
                    if (roomRepository.existsBlockedRoomBetween(guide.getAuthor(), me)) {
                        log.warn(
                                ApiLogSupport.BUSINESS_FLOW,
                                "chat",
                                "openRoom",
                                "BLOCKED",
                                "guideId=" + guideId + ", readerId=" + me.getId() + ", authorId=" + guide.getAuthor().getId()
                        );
                        throw new IllegalStateException("차단된 사용자와는 새 채팅을 시작할 수 없습니다.");
                    }
                    return roomRepository.save(GuideChatRoom.of(guide, me));
                });

        log.info(
                ApiLogSupport.BUSINESS_FLOW,
                "chat",
                "openRoom",
                "SUCCESS",
                "roomId=" + room.getId() + ", guideId=" + guideId + ", readerId=" + me.getId()
        );
        return toRoomResponse(room, me);
    }

    // Stomp 메세지 전송용 메소드
    public SocketMessageResult sendSocketMessage(Long roomId, String loginId, String content){
        User me = userService.getCurrentUser(loginId);

        // 메세지를 보낼 채팅방 찾기
        GuideChatRoom room = roomRepository.findById(roomId)
                .orElseThrow(() -> new IllegalArgumentException("채팅방을 찾을 수 없습니다."));

        if (!room.hasParticipant((me))){ // 현재 유저가 이 채팅방의 author인지, reader인지 확인
            throw new IllegalStateException("이 채팅방에 메세지를 보낼 수 없습니다.");
        }

        if (room.isBlocked()) {
            throw new IllegalStateException("차단된 대화입니다. 더 이상 메세지를 보낼 수 없습니다.");
        }

        GuideChatMessage message = GuideChatMessage.of(room, me, content); // 채팅메세지를 만들어줌
        GuideChatMessage savedMsg = messageRepository.save(message); // 메세지를 저장한다

        room.restoreForAll(); // 누군가 대화 목록에서 지웠던 방이어도 새 메시지가 오면 양쪽 목록에 다시 보이게 한다
        room.touch(); // 채팅방 UpdateAt을 현재 시간으로 갱신해서 최신 대화방으로 올라오게 함 ]

        log.info(
                ApiLogSupport.BUSINESS_FLOW,
                "chat",
                "sendSocketMessage",
                "SUCCESS",
                "roomId=" + roomId + ", senderId=" + me.getId() + ", messageId=" + savedMsg.getId() + ", contentLength=" + safeContentLength(content)
        );
        return new SocketMessageResult(
                GuideChatDto.MessageResponse.of(savedMsg),
                userSummaries(room, savedMsg),
                List.of(room.getAuthor().getLoginId(), room.getReader().getLoginId())
        );
    }

    public GuideChatDto.ReadReceipt readRoom(Long roomId, String loginId, Long throughMessageId) {
        User me = userService.getCurrentUser(loginId);
        GuideChatRoom room = roomRepository.findById(roomId)
                .orElseThrow(() -> new IllegalArgumentException("채팅방을 찾을 수 없습니다."));
        if (!room.hasParticipant(me)) throw new AccessDeniedException("이 채팅방을 읽을 수 없습니다.");
        if (throughMessageId == null || !messageRepository.existsByIdAndRoomId(throughMessageId, roomId)) {
            throw new IllegalArgumentException("해당 방에서 확인한 메시지 ID가 필요합니다.");
        }
        messageRepository.markReadThrough(roomId, me, throughMessageId);
        return new GuideChatDto.ReadReceipt("read", roomId, me.getId(), throughMessageId,
                messageRepository.countByRoomAndSenderNotAndReadFalse(room, me));
    }

    public GuideChatDto.RoomResponse blockRoom(Long roomId, String loginId) {
        User me = userService.getCurrentUser(loginId);
        GuideChatRoom room = roomRepository.findById(roomId)
                .orElseThrow(() -> new IllegalArgumentException("채팅방을 찾을 수 없습니다."));

        if (!room.hasParticipant(me)) {
            throw new IllegalArgumentException("이 채팅방을 차단할 수 없습니다.");
        }

        roomRepository.findRoomsBetween(room.getAuthor(), room.getReader())
                .forEach(chatRoom -> chatRoom.block(me));

        log.warn(
                ApiLogSupport.BUSINESS_FLOW,
                "chat",
                "blockRoom",
                "BLOCKED",
                "roomId=" + roomId + ", blockedByUserId=" + me.getId()
        );
        return toRoomResponse(room, me);
    }

    public void hideRoom(Long roomId, String loginId) {
        User me = userService.getCurrentUser(loginId);
        GuideChatRoom room = roomRepository.findById(roomId)
                .orElseThrow(() -> new IllegalArgumentException("채팅방을 찾을 수 없습니다."));

        room.hideFor(me);
        log.info(
                ApiLogSupport.BUSINESS_FLOW,
                "chat",
                "hideRoom",
                "SUCCESS",
                "roomId=" + roomId + ", userId=" + me.getId()
        );
    }

    private Map<String, GuideChatDto.RoomResponse> userSummaries(GuideChatRoom room, GuideChatMessage message) {
        Map<String, GuideChatDto.RoomResponse> updates = new java.util.LinkedHashMap<>();
        for (User participant : List.of(room.getAuthor(), room.getReader())) {
            updates.put(participant.getLoginId(), GuideChatDto.RoomResponse.summary(room, message,
                    messageRepository.countByRoomAndSenderNotAndReadFalse(room, participant)));
        }
        return updates;
    }

    private GuideChatDto.RoomResponse toRoomResponse(GuideChatRoom room, User me) {
        return page(room, me, null, 50);
    }

    private GuideChatDto.RoomResponse page(GuideChatRoom room, User me, Long beforeId, int size) {
        List<GuideChatMessage> rows = messageRepository.findPage(room.getId(),
                beforeId == null ? Long.MAX_VALUE : beforeId, PageRequest.of(0, size + 1));
        boolean hasMore = rows.size() > size;
        List<GuideChatMessage> page = new ArrayList<>(rows.subList(0, Math.min(size, rows.size())));
        Collections.reverse(page);
        return GuideChatDto.RoomResponse.page(room, page, hasMore,
                messageRepository.countByRoomAndSenderNotAndReadFalse(room, me));
    }

    private int safeContentLength(String content) {
        return content == null ? 0 : content.length();
    }
}
