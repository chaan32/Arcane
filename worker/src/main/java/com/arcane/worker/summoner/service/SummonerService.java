package com.arcane.worker.summoner.service;

import com.arcane.worker.ranker.dto.RiotRankerDto;
import com.arcane.worker.ranker.tier.Tier;
import com.arcane.worker.riot.dto.ProfileResDto;
import com.arcane.worker.riot.dto.RiotAccountDto;
import com.arcane.worker.summoner.entity.SummonerEntity;
import com.arcane.worker.dataset.service.SummonerIdentityStore;
import com.arcane.worker.summoner.repository.SummonerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class SummonerService {
    /** 한 번에 읽고 갱신하는 소환사 수. */
    public static final int CHUNK = 500;

    private final SummonerRepository summonerRepository;
    private final SummonerIdentityStore identities;

//    public SummonerEntity saveSummoner(RiotAccountDto riotAccountDto) {
//        return summonerRepository.findSummonerEntityByPuuid(riotAccountDto.puuid())
//                .orElseGet(() -> summonerRepository.save(new SummonerEntity(riotAccountDto)));
//    }
    /** 한 트랜잭션으로 묶으면 findOrCreate가 따로 커밋한 행이 이 트랜잭션의 스냅샷에 보이지 않는다. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public SummonerEntity saveSummoner(RiotAccountDto dto){
        if (dto==null || dto.puuid() == null || dto.puuid().isBlank()){
            throw new IllegalArgumentException("puuid가 비어 있습니다.");
        }
        String trimmedGameName = dto.gameName().replace(" ", "");

        // 키 2로 먼저 저장된 같은 사람이 있으면 새 행을 만들지 않고 이어받는다.
        identities.findOrCreate(dto.puuid(), dto.gameName(), dto.tagLine());
        summonerRepository.upsertIdentity(
                dto.puuid(), dto.gameName(), trimmedGameName, dto.tagLine()
        );
        return summonerRepository.findSummonerEntityByPuuid(dto.puuid())
                .orElseThrow(() -> new IllegalStateException(
                        "소환사 UPSERT 후 조회에 실패했습니다. puuid=" + dto.puuid()
                ));
    }

    /** 랭커 한 묶음의 점수를 갱신하고, DB에 있는 사람만 받은 순서대로 돌려준다. */
    public List<SummonerEntity> updateRankerScores(Tier tier, List<RiotRankerDto> rankers) {
        Map<String, SummonerEntity> stored = summonerRepository
                .findAllByPuuidIn(rankers.stream().map(RiotRankerDto::getPuuid).toList()).stream()
                .collect(Collectors.toMap(SummonerEntity::getPuuid, Function.identity()));

        List<SummonerEntity> updated = new ArrayList<>();
        for (RiotRankerDto ranker : rankers) {
            SummonerEntity summoner = stored.get(ranker.getPuuid());
            if (summoner == null) {
                continue;
            }
            if (shouldUpdateRankInfo(summoner, ranker)) {
                summoner.updateTier(ranker);
            }
            summoner.setSoloRankTier(tier);
            updated.add(summoner);
        }
        return updated;
    }

    @Transactional(readOnly = true)
    public Set<String> findKnownPuuids(List<String> puuids) {
        return new HashSet<>(summonerRepository.findKnownPuuids(puuids));
    }

    /** 아이콘이나 레벨이 비어 있는 사람만 받은 순서대로 돌려준다. */
    @Transactional(readOnly = true)
    public List<String> findPuuidsWithoutProfile(List<String> puuids) {
        Set<String> missing = new HashSet<>();
        for (int from = 0; from < puuids.size(); from += CHUNK) {
            missing.addAll(summonerRepository.findPuuidsWithoutProfile(
                    puuids.subList(from, Math.min(puuids.size(), from + CHUNK))));
        }
        return puuids.stream().filter(missing::contains).toList();
    }

    private boolean shouldUpdateRankInfo(SummonerEntity summoner, RiotRankerDto rankerDto) {
        return !equalsNullable(summoner.getSoloRankLP(), rankerDto.getLeaguePoints())
                || !equalsNullable(summoner.getSoloRankWin(), rankerDto.getWins())
                || !equalsNullable(summoner.getSoloRankDefeat(), rankerDto.getLosses());
    }

    private boolean equalsNullable(Integer left, Integer right) {
        if (left == null) {
            return right == null;
        }

        return left.equals(right);
    }

    public void updateProfile(String puuid, ProfileResDto profileResDto) {
        if (profileResDto == null) {
            return;
        }

        summonerRepository
                .findSummonerEntityByPuuid(puuid)
                .ifPresent(summoner -> summoner.updateProfile(profileResDto));
    }
}
