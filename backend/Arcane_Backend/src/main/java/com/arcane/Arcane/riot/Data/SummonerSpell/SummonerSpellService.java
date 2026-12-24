package com.arcane.Arcane.riot.Data.SummonerSpell;

import com.arcane.Arcane.riot.Data.SummonerSpell.dto.SmmrSpellDto;
import com.arcane.Arcane.riot.Data.SummonerSpell.dto.SummonerSpellView;
import com.arcane.Arcane.riot.Data.SummonerSpell.dto.SmmrSpellResponseDto;
import com.arcane.Arcane.riot.Data.SummonerSpell.repository.SummonerSpellRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.PathMatcher;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDateTime;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class SummonerSpellService {
    private final PathMatcher pathMatcher;
    @Value("${riot.patch-version}")
    private String patchVersion;
    private final RestTemplate restTemplate;
    private final SummonerSpellRepository summonerSpellRepository;


    public void importSummonerSpells() {
        String url = "https://ddragon.leagueoflegends.com/cdn/" + patchVersion + "/data/ko_KR/summoner.json";


        SmmrSpellResponseDto response = restTemplate.getForObject(url, SmmrSpellResponseDto.class);

        if (response != null && response.getData() != null) {

            for (SmmrSpellDto dto : response.getData().values()) {


                Long spellId = Long.parseLong(dto.getKey());
                String fullUrl = "https://ddragon.leagueoflegends.com/cdn/"+patchVersion+"/img/spell/";
                SmmrSpell spell = SmmrSpell.builder()
                        .spellId(spellId)
                        .name(dto.getName())
                        .description(dto.getDescription())
                        .imageFull(fullUrl+dto.getImage().getFull())
                        .version(patchVersion)
                        .active(true)
                        .updatedAt(LocalDateTime.now())
                        .build();

                summonerSpellRepository.save(spell);
            }
        }
    }
    public java.util.List<SummonerSpellView> findSpells(java.util.Collection<Long> ids) {
        var spells = ids == null || ids.isEmpty()
                ? summonerSpellRepository.findAll()
                : summonerSpellRepository.findAllById(ids);
        return spells.stream().map(SummonerSpellView::from).toList();
    }

    public Optional<SummonerSpellView> findSpell(Long id) {
        return summonerSpellRepository.findById(id).map(SummonerSpellView::from);
    }

    public Boolean isSpellDbEmpty() {
        return summonerSpellRepository.count() == 0;
    }
}
