package com.arcane.Arcane.riot.Data;

import com.arcane.Arcane.riot.AdditionalData.service.AdditionalDataService;
import com.arcane.Arcane.riot.Data.Champion.ChampionService;
import com.arcane.Arcane.riot.Data.Rune.RuneService;
import com.arcane.Arcane.riot.Data.SummonerSpell.SummonerSpellService;
import com.arcane.Arcane.riot.Ranker.Sheduler.RankerScheduler;
import com.arcane.Arcane.riot.Ranker.service.RankerService;
import com.arcane.Arcane.web.Statistics.service.StatisticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.io.IOException;

@Service
@RequiredArgsConstructor
public class GameDataOperations {
    private final ChampionService champions;
    private final RuneService runes;
    private final SummonerSpellService spells;
    private final AdditionalDataService additionalData;
    private final RankerService rankers;
    private final RankerScheduler rankingScheduler;
    private final StatisticsService statistics;

    public enum Resource {
        CHAMPIONS, RUNES, SPELLS, RANKER_PROFILES, CHALLENGER, GRANDMASTER, MASTER, MOCK_STATISTICS
    }

    public void run(Resource resource) throws IOException, InterruptedException {
        switch (resource) {
            case CHAMPIONS -> champions.importChampions();
            case RUNES -> runes.importRunes();
            case SPELLS -> spells.importSummonerSpells();
            case RANKER_PROFILES -> additionalData.downloadRankersProfile();
            case CHALLENGER -> rankers.saveChallenger();
            case GRANDMASTER -> rankers.saveGrandMasters();
            case MASTER -> rankers.saveMasters();
            case MOCK_STATISTICS -> statistics.createAllPositionStatistics();
        }
    }

    public String requestRankingUpdate() {
        return rankingScheduler.runRankingUpdateNow();
    }

    public String patchVersion(boolean live) {
        return live ? additionalData.getCurrentPatchVersion() : additionalData.getCurrentPatchVersionFromRedis();
    }
}
