package com.arcane.worker.dataset.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoClients;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import com.arcane.worker.common.WorkerHttpConfig;
import org.springframework.boot.web.client.RestTemplateBuilder;
import java.util.Collections;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@EnabledIfEnvironmentVariable(named="ARCANE_TEST_ISOLATED_DB", matches="arcane_verify_[a-z0-9]+")
class MatchScorePersistenceIT {
    @Test void realInferencePersistsTenParticipantsAndRepairsPendingWithoutOverwritingZero() {
        String database=System.getenv("ARCANE_TEST_ISOLATED_DB");
        var source=new DriverManagerDataSource("jdbc:mysql://localhost:3307/"+database,"root",System.getenv("SPRING_DATASOURCE_PASSWORD"));
        var jdbc=new JdbcTemplate(source);
        var mapper=new ObjectMapper();
        var identities=mock(SummonerIdentityStore.class);
        when(identities.findOrCreate(anyString(),anyString(),anyString())).thenAnswer(i->Long.parseLong(i.<String>getArgument(0).substring(7))+1);
        var match=mapper.createObjectNode(); var info=match.putObject("info");
        info.put("gameCreation",1797470000000L).put("gameDuration",1480).put("gameEndTimestamp",1797471480000L).put("queueId",420).put("gameMode","CLASSIC").put("gameVersion","16.24.1");
        var participants=info.putArray("participants");
        for(int i=0;i<10;i++) participants.addObject().put("puuid","testid-"+i).put("riotIdGameName","test-"+i).put("riotIdTagline","KR1").put("championId",19).put("champLevel",16).put("kills",6+i).put("deaths",5).put("assists",10).put("totalDamageDealtToChampions",16540).put("totalMinionsKilled",20).put("neutralMinionsKilled",96).put("teamPosition","JUNGLE").put("win",true);
        try(var mongoClient=MongoClients.create("mongodb://localhost:27017")) {
            var mongo=new MongoTemplate(mongoClient,database);
            try {
                var transactions=new DataSourceTransactionManager(source);
                var pending=mock(MatchScoreClient.class);
                when(pending.predict(any(),any())).thenReturn(Collections.nCopies(10,null));
                var failedService=new MatchDatasetPersistenceService(jdbc,mongo,mapper,identities,transactions,pending);
                failedService.persist("KR_SCORE_LOCAL_TEST",match,true,true);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM match_participant WHERE our_score IS NULL",Integer.class)).isEqualTo(10);
                var real=new MatchDatasetPersistenceService(jdbc,mongo,mapper,identities,transactions,new MatchScoreClient(new WorkerHttpConfig().workerRestTemplate(new RestTemplateBuilder()),"http://localhost:8864"));
                real.persist("KR_SCORE_LOCAL_TEST",match,true,true);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM match_participant WHERE our_score BETWEEN 1 AND 100",Integer.class)).isEqualTo(10);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM match_participant WHERE our_score=team_luck_score",Integer.class)).isEqualTo(10);
                jdbc.update("UPDATE match_participant SET our_score=0,team_luck_score=0 WHERE summoner_id=1");
                real.persist("KR_SCORE_LOCAL_TEST",match,true,true);
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM match_participant",Integer.class)).isEqualTo(10);
                assertThat(jdbc.queryForObject("SELECT our_score FROM match_participant WHERE summoner_id=1",Integer.class)).isZero();
                assertThat(mongo.getCollection("riot_match_participant_raw").countDocuments()).isEqualTo(10);
            } finally { mongo.getDb().drop(); }
        }
    }
}
