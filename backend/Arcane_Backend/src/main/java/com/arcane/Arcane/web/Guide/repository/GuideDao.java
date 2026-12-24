package com.arcane.Arcane.web.Guide.repository;

import com.arcane.Arcane.riot.Data.Champion.Champion;
import com.arcane.Arcane.web.Guide.domain.Guide;
import com.arcane.Arcane.web.Guide.dto.GuideDto;
import com.arcane.Arcane.web.Guide.mongo.GuideContentStore;
import com.arcane.Arcane.web.User.domain.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
@Slf4j
public class GuideDao {
    private final GuideRepository metadata;
    private final GuideContentStore contents;
    private final PlatformTransactionManager transactions;

    public Guide create(String title, String body, Champion champion, User author) {
        return metadata.save(new Guide(title, champion, author, contents.insert(body), GuideDto.buildSummary(body)));
    }

    public void replace(Guide guide, String title, String body) {
        String previous = guide.getContentId();
        guide.update(title, contents.insert(body), GuideDto.buildSummary(body));
        metadata.flush();
        contents.retireAfterCommit(previous);
    }

    public void delete(Guide guide) {
        metadata.delete(guide);
        contents.retireAfterCommit(guide.getContentId());
    }

    public Optional<Guide> find(Long id) {
        return metadata.findById(id);
    }

    public Optional<Guide> lock(Long id) {
        return metadata.findForUpdate(id);
    }

    public List<Guide> list(Long championId) {
        return championId == null ? metadata.findAllByOrderByUpdatedAtDesc()
                : metadata.findByChampionIdOrderByUpdatedAtDesc(championId);
    }

    public Page<Guide> page(Long championId, int page, int size) {
        var pageable = PageRequest.of(page, size);
        return championId == null ? metadata.findAllByOrderByUpdatedAtDescIdDesc(pageable)
                : metadata.findByChampionIdOrderByUpdatedAtDescIdDesc(championId, pageable);
    }

    public List<Guide> byIds(Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : metadata.findByIdIn(ids);
    }

    public StoredGuide load(Guide guide) {
        return new StoredGuide(guide, contents.read(guide));
    }

    // 요약이 저장된 공략은 본문(Mongo)을 읽지 않고, 요약이 없는 옛 공략만 본문에서 계산해 저장해 둔다.
    public Map<Long, String> summaries(List<Guide> guides) {
        Map<Long, String> result = new HashMap<>();
        List<Guide> missing = new ArrayList<>();
        for (Guide guide : guides) {
            if (guide.getSummary() != null) result.put(guide.getId(), guide.getSummary());
            else missing.add(guide);
        }
        for (StoredGuide stored : loadAll(missing)) {
            String summary = GuideDto.buildSummary(stored.body());
            result.put(stored.guide().getId(), summary);
            backfillSummary(stored.guide().getId(), summary);
        }
        return result;
    }

    // 읽기 전용 트랜잭션 밖에서 저장해야 하므로 별도 트랜잭션으로 실행한다. 실패해도 목록 응답에는 영향이 없다.
    private void backfillSummary(Long id, String summary) {
        try {
            var template = new TransactionTemplate(transactions);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            template.execute(status -> metadata.updateSummary(id, summary));
        } catch (RuntimeException failure) {
            log.warn("Could not backfill guide summary. guideId={}", id, failure);
        }
    }

    public List<StoredGuide> loadAll(List<Guide> guides) {
        var bodies = contents.readAll(guides);
        return guides.stream().map(guide -> new StoredGuide(guide, contents.body(guide, bodies))).toList();
    }

    public Page<Guide> search(String keyword, int limit) {
        List<String> contentIds = contents.findIdsContaining(keyword);
        String pattern = "%" + keyword.toLowerCase(Locale.ROOT)
                .replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        return metadata.searchByTitleContentOrChampion(pattern,
                contentIds.isEmpty() ? List.of("") : contentIds, PageRequest.of(0, limit));
    }

    public int incrementViews(Long id) {
        return metadata.incrementViews(id);
    }

    public int incrementReaction(Long id, boolean like) {
        return like ? metadata.incrementLikes(id) : metadata.incrementDislikes(id);
    }

    public MigrationResult migrate(int limit) {
        List<Guide> batch = metadata.findLegacyForUpdate(PageRequest.of(0, limit));
        for (Guide guide : batch) {
            String id = contents.insert(guide.getLegacyContent());
            if (metadata.migrateContent(guide.getId(), id) != 1) {
                throw new IllegalStateException("Could not link migrated guide. guideId=" + guide.getId());
            }
        }
        return new MigrationResult(batch.size(), metadata.countByContentIdIsNull());
    }

    public long count() {
        return metadata.count();
    }

    public long countByTitlePrefix(String prefix) {
        return metadata.countByTitleStartingWith(prefix);
    }

    public record StoredGuide(Guide guide, String body) {}
    public record MigrationResult(int migrated, long remaining) {}
}
