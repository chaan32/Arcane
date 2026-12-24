package com.arcane.Arcane.web.Guide.mongo;

import com.arcane.Arcane.web.Guide.domain.Guide;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
@Slf4j
public class GuideContentStore {
    private static final Duration READ_GRACE_PERIOD = Duration.ofMinutes(5);
    private final MongoTemplate mongo;
    private volatile boolean ttlIndexReady;

    public String insert(String body) {
        if (body == null) {
            throw new IllegalArgumentException("공략 본문이 필요합니다.");
        }
        String id = UUID.randomUUID().toString();
        // Register before inserting so a failed or rolled-back SQL transaction drops the unpublished revision.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    try {
                        mongo.remove(byId(id), GuideContent.class);
                    } catch (RuntimeException failure) {
                        log.warn("Could not remove rolled-back guide content. contentId={}", id, failure);
                    }
                }
            }
        });
        mongo.insert(new GuideContent(id, body, null));
        return id;
    }

    public void retireAfterCommit(String id) {
        if (id == null) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    ensureTtlIndex();
                    // A reader may still hold the previous SQL snapshot.
                    mongo.updateFirst(byId(id), new Update().set("expiresAt", Instant.now().plus(READ_GRACE_PERIOD)),
                            GuideContent.class);
                } catch (RuntimeException failure) {
                    log.warn("Could not schedule guide content cleanup. contentId={}", id, failure);
                }
            }
        });
    }

    public String read(Guide guide) {
        if (guide.getContentId() == null) return guide.getLegacyContent();
        GuideContent content = mongo.findById(guide.getContentId(), GuideContent.class);
        if (content == null) throw unavailable();
        return content.body();
    }

    public Map<String, String> readAll(Collection<Guide> guides) {
        List<String> ids = guides.stream().map(Guide::getContentId).filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) return Map.of();
        return mongo.find(Query.query(Criteria.where("_id").in(ids)), GuideContent.class).stream()
                .collect(Collectors.toMap(GuideContent::id, GuideContent::body));
    }

    public String body(Guide guide, Map<String, String> contents) {
        if (guide.getContentId() == null) return guide.getLegacyContent();
        String body = contents.get(guide.getContentId());
        if (body == null) throw unavailable();
        return body;
    }

    public List<String> findIdsContaining(String keyword) {
        Query query = Query.query(Criteria.where("body").regex(Pattern.compile(Pattern.quote(keyword),
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE)));
        query.fields().include("_id");
        return mongo.find(query, GuideContent.class).stream().map(GuideContent::id).toList();
    }

    private synchronized void ensureTtlIndex() {
        if (!ttlIndexReady) {
            mongo.indexOps(GuideContent.class).ensureIndex(new Index().on("expiresAt", Sort.Direction.ASC)
                    .named("guide_content_expiration").expire(Duration.ZERO));
            ttlIndexReady = true;
        }
    }

    private Query byId(String id) {
        return Query.query(Criteria.where("_id").is(id));
    }

    private ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "공략 본문을 불러올 수 없습니다.");
    }
}
