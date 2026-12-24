package com.arcane.Arcane;

import com.arcane.Arcane.web.Chat.domain.*;
import com.arcane.Arcane.web.Chat.repository.*;
import com.arcane.Arcane.web.Guide.domain.Guide;
import com.arcane.Arcane.web.User.domain.*;
import com.arcane.Arcane.riot.Data.Champion.Champion;
import com.arcane.Arcane.riot.summoner.domain.Summoner;
import com.arcane.Arcane.riot.summoner.repository.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ContextConfiguration;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="ARCANE_TEST_ISOLATED_DB", matches="arcane_verify_[a-z0-9]+")
@DataJpaTest(showSql=false, properties={
    "spring.datasource.url=jdbc:mysql://localhost:3307/${ARCANE_TEST_ISOLATED_DB}",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.properties.hibernate.generate_statistics=true"
})
@AutoConfigureTestDatabase(replace=AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes=BoundedReadRepositoryIT.Config.class)
class BoundedReadRepositoryIT {
    @Configuration
    @EntityScan("com.arcane.Arcane")
    @EnableJpaRepositories(basePackageClasses={GuideChatMessageRepository.class, SummonerRepository.class})
    static class Config {}
    @Autowired EntityManager em;
    @Autowired GuideChatMessageRepository messages;
    @Autowired SummonerRepository summoners;

    @BeforeEach void verifyIsolation() {
        assertThat(em.createNativeQuery("select database()").getSingleResult()).isEqualTo(System.getenv("ARCANE_TEST_ISOLATED_DB"));
    }
    User user(String id) {
        User u=User.builder().loginId(id).role(Role.USER).build(); em.persist(u); return u;
    }
    @Test void retrievesOneLatestMessagePerRoomWithTimestampTieAndUnreadAggregation() {
        User author=user("author"), reader=user("reader");
        Champion champion=Champion.builder().id(86L).nameEn("Garen").build(); em.persist(champion);
        Guide guide=Guide.builder().title("test").author(author).champion(champion).build(); em.persist(guide);
        GuideChatRoom room=GuideChatRoom.of(guide,reader); em.persist(room);
        GuideChatRoom empty=GuideChatRoom.of(guide,author); em.persist(empty);
        for(int i=0;i<200;i++) em.persist(GuideChatMessage.of(room,reader,"history"+i));
        GuideChatMessage last=GuideChatMessage.of(room,author,"latest mine"); em.persist(last);
        GuideChatMessage olderWithHigherId=GuideChatMessage.of(room,reader,"older timestamp"); em.persist(olderWithHigherId);
        em.flush();
        em.createNativeQuery("update guide_chat_message set created_at='2026-01-01 00:00:00' where room_id=:id")
          .setParameter("id",room.getId()).executeUpdate();
        em.createNativeQuery("update guide_chat_message set created_at='2025-01-01 00:00:00' where id=:id")
          .setParameter("id",olderWithHigherId.getId()).executeUpdate();
        long roomId=room.getId(), emptyId=empty.getId(), lastId=last.getId();
        em.clear();
        var latest=messages.findLatestByRoomIds(List.of(roomId,emptyId));
        assertThat(latest).hasSize(1);
        assertThat(latest.getFirst().getId()).isEqualTo(lastId);
        assertThat(latest.getFirst().getSender().getLoginId()).isEqualTo("author");
        var unread=messages.countUnreadByRoomIds(List.of(roomId,emptyId),author);
        assertThat(unread).hasSize(1); assertThat(unread.getFirst().getUnreadCount()).isEqualTo(201);
    }
    @Test void closedProjectionPagesDoNotRetainSummonerEntitiesAndUseStableBoundary() {
        for(int i=0;i<501;i++) em.persist(Summoner.builder().gameName("player"+i).trimmedGameName("player"+i)
            .tagLine("KR1").puuid("test-puuid-"+i).soloRankLP(50).build());
        em.flush(); em.clear();
        long upper=summoners.findMaxId();
        var first=summoners.findByIdGreaterThanAndIdLessThanEqualOrderByIdAsc(0L,upper,PageRequest.of(0,500));
        var second=summoners.findByIdGreaterThanAndIdLessThanEqualOrderByIdAsc(first.getLast().getId(),upper,PageRequest.of(0,500));
        assertThat(first).hasSize(500); assertThat(second).hasSize(1);
        assertThat(second.getFirst().getId()).isEqualTo(upper);
        assertThat(first.getFirst().getSoloRankLP()).isEqualTo(50);
        var session=em.unwrap(org.hibernate.engine.spi.SessionImplementor.class);
        assertThat(session.getPersistenceContext().getNumberOfManagedEntities()).isZero();
    }
}
