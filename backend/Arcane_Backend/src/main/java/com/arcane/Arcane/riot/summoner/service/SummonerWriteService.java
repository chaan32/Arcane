package com.arcane.Arcane.riot.summoner.service;

import com.arcane.Arcane.common.Redis.SummonerCreationLock;
import com.arcane.Arcane.riot.summoner.domain.Summoner;
import com.arcane.Arcane.riot.summoner.repository.SummonerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SummonerWriteService {
    private final SummonerRepository summonerRepository;
    private final SummonerCreationLock lock;
    private final TransactionTemplate creationTransaction;

    public SummonerWriteService(SummonerRepository summonerRepository, SummonerCreationLock lock,
            PlatformTransactionManager transactionManager) {
        this.summonerRepository = summonerRepository;
        this.lock = lock;
        this.creationTransaction = new TransactionTemplate(transactionManager);
        this.creationTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Summoner saveAndFlush(Summoner summoner) {
        return summonerRepository.saveAndFlush(summoner);
    }

    public Summoner insertIgnoreAndFind(Summoner candidate) {
        String puuid = candidate.getPuuid();
        return summonerRepository.findSummonerByPuuid(puuid)
                .orElseGet(() -> lock.execute(puuid, () -> insertIfMissing(candidate)));
    }

    private Summoner insertIfMissing(Summoner candidate) {
        String puuid = candidate.getPuuid();
        return summonerRepository.findSummonerByPuuid(puuid)
                .orElseGet(() -> creationTransaction.execute(ignored -> {
                    // 키 2로 먼저 저장된 같은 사람이 있으면 새 행을 만들지 않고 이어받는다.
                    var placeholders = summonerRepository.findPlaceholderIds(
                            candidate.getTrimmedGameName(), candidate.getGameName(), candidate.getTagLine());
                    if (placeholders.size() != 1
                            || summonerRepository.claimPlaceholder(placeholders.getFirst(), puuid) != 1) {
                        summonerRepository.insertIgnore(candidate);
                    }
                    return summonerRepository.findSummonerByPuuid(puuid).orElseThrow();
                }));
    }
}
