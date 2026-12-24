package com.arcane.Arcane.web.Chat.repository;

import com.arcane.Arcane.web.Chat.domain.GuideChatMessage;
import com.arcane.Arcane.web.Chat.domain.GuideChatRoom;
import com.arcane.Arcane.web.User.domain.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;

public interface GuideChatMessageRepository extends JpaRepository<GuideChatMessage, Long> {
    // sender를 조인으로 함께 읽지 않는다. users가 작으면 옵티마이저가 해시 조인을 골라 방의 메시지를 전부 읽은 뒤 자르는데,
    // 조인 없이 (room_id, id) 인덱스로 필요한 만큼만 읽고 보낸 사람은 배치 조회(default_batch_fetch_size)로 읽는다.
    @Query("select m from GuideChatMessage m where m.room.id = :roomId and m.id < :beforeId order by m.id desc")
    List<GuideChatMessage> findPage(@Param("roomId") Long roomId, @Param("beforeId") Long beforeId, Pageable pageable);

    boolean existsByIdAndRoomId(Long id, Long roomId);

    long countByRoomAndSenderNotAndReadFalse(GuideChatRoom room, User sender);

    @Modifying(flushAutomatically = true)
    @Query("""
            update GuideChatMessage m set m.read = true where m.room.id = :roomId
            and m.sender <> :reader and m.read = false and m.id <= :throughId
            """)
    int markReadThrough(@Param("roomId") Long roomId, @Param("reader") User reader,
                        @Param("throughId") Long throughId);

    // 방별 최신 메시지는 두 단계로 읽는다. 먼저 방마다 가장 큰 id만 구하고(인덱스만 사용, 방 수만큼의 행),
    // 그 id들로 메시지를 읽는다. 한 쿼리의 IN 서브쿼리로 쓰면 메시지 테이블 전체를 훑는다.
    @Query("""
            select max(m.id) from GuideChatMessage m
            where m.room.id in :roomIds group by m.room.id
            """)
    List<Long> findLatestIdsByRoomIds(@Param("roomIds") List<Long> roomIds);

    @EntityGraph(attributePaths = "sender")
    List<GuideChatMessage> findByIdIn(Collection<Long> ids);

    default List<GuideChatMessage> findLatestByRoomIds(List<Long> roomIds) {
        List<Long> ids = findLatestIdsByRoomIds(roomIds);
        return ids.isEmpty() ? List.of() : findByIdIn(ids);
    }

    interface UnreadCount {
        Long getRoomId();
        long getUnreadCount();
    }

    @Query("""
            select m.room.id as roomId, count(m) as unreadCount from GuideChatMessage m
            where m.room.id in :roomIds and m.sender <> :reader and m.read = false
            group by m.room.id
            """)
    List<UnreadCount> countUnreadByRoomIds(@Param("roomIds") List<Long> roomIds,
                                         @Param("reader") User reader);

}
