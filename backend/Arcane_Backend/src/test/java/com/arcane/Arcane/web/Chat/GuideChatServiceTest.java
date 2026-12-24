package com.arcane.Arcane.web.Chat;

import com.arcane.Arcane.web.Chat.domain.*;
import com.arcane.Arcane.web.Chat.repository.*;
import com.arcane.Arcane.web.Chat.service.GuideChatService;
import com.arcane.Arcane.web.Guide.domain.Guide;
import com.arcane.Arcane.web.Guide.repository.GuideRepository;
import com.arcane.Arcane.web.User.domain.User;
import com.arcane.Arcane.web.User.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class GuideChatServiceTest {
    final GuideChatRoomRepository rooms = mock(GuideChatRoomRepository.class);
    final GuideChatMessageRepository messages = mock(GuideChatMessageRepository.class);
    final UserService users = mock(UserService.class);
    final GuideChatService service = new GuideChatService(rooms,messages,mock(GuideRepository.class),users);
    User user(long id) {
        User u = User.builder().loginId("user" + id).build(); ReflectionTestUtils.setField(u,"id",id); return u;
    }
    GuideChatRoom room(long id, User author, User reader) {
        Guide guide = Guide.builder().title("guide").author(author).build();
        ReflectionTestUtils.setField(guide,"id",id);
        GuideChatRoom room = GuideChatRoom.of(guide,reader); ReflectionTestUtils.setField(room,"id",id); return room;
    }
    @Test void listReturnsOnlyLastMessageAndAggregateUnreadExcludingHiddenAndEmptyRooms() {
        User me=user(1), other=user(2);
        var visible=room(1,me,other); var hidden=room(2,me,other); var empty=room(3,me,other);
        hidden.hideFor(me);
        when(users.getCurrentUser("me")).thenReturn(me);
        when(rooms.findByAuthorOrReaderOrderByUpdatedAtDesc(me,me)).thenReturn(List.of(visible,hidden,empty));
        var latest=GuideChatMessage.of(visible,me,"last sent by me");
        when(messages.findLatestByRoomIds(List.of(1L,3L))).thenReturn(List.of(latest));
        var count=mock(GuideChatMessageRepository.UnreadCount.class);
        when(count.getRoomId()).thenReturn(1L); when(count.getUnreadCount()).thenReturn(40L);
        when(messages.countUnreadByRoomIds(List.of(1L,3L),me)).thenReturn(List.of(count));
        var result=service.findMyRooms("me");
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().getMessages()).hasSize(1);
        assertThat(result.getFirst().getUnreadCount()).isEqualTo(40L);
        assertThat(result.getFirst().isHistoryLoaded()).isFalse();
        verify(messages,never()).findPage(any(),any(),any());
    }
    @Test void detailRequiresMembershipBeforeLoadingAnyMessages() {
        var room=room(1,user(1),user(2)); when(rooms.findById(1L)).thenReturn(Optional.of(room));
        when(users.getCurrentUser("outsider")).thenReturn(user(3));
        assertThatThrownBy(() -> service.findRoom(1L,"outsider")).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(messages);
    }
    @Test void participantGetsBoundedPage() {
        User me=user(1); var room=room(1,me,user(2));
        when(users.getCurrentUser("me")).thenReturn(me); when(rooms.findById(1L)).thenReturn(Optional.of(room));
        when(messages.findPage(eq(1L),eq(Long.MAX_VALUE),any())).thenReturn(List.of(GuideChatMessage.of(room,me,"first"),GuideChatMessage.of(room,me,"last")));
        var result=service.findRoom(1L,"me");
        assertThat(result.getMessages()).hasSize(2); assertThat(result.isHistoryLoaded()).isTrue();
    }
}
