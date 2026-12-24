package com.arcane.Arcane.web.Guide.mongo;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GuideContentStoreTest {
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final GuideContentStore contents = new GuideContentStore(mongo);

    @BeforeEach
    void beginSynchronization() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void clearSynchronization() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    @Test
    void removesAnUnpublishedRevisionOnSqlRollback() {
        String id = contents.insert("공략 본문");
        verify(mongo).insert(new GuideContent(id, "공략 본문", null));
        verify(mongo, never()).remove(any(Query.class), eq(GuideContent.class));

        TransactionSynchronizationManager.getSynchronizations()
                .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        verify(mongo).remove(any(Query.class), eq(GuideContent.class));
    }

    @Test
    void startsExpirationOnlyAfterSqlCommit() {
        when(mongo.indexOps(GuideContent.class)).thenReturn(mock(IndexOperations.class));
        contents.retireAfterCommit("old-revision");
        verify(mongo, never()).updateFirst(any(Query.class), any(Update.class), eq(GuideContent.class));

        var callbacks = TransactionSynchronizationManager.getSynchronizations();
        assertThat(callbacks).hasSize(1);
        callbacks.forEach(TransactionSynchronization::afterCommit);

        verify(mongo).updateFirst(any(Query.class), any(Update.class), eq(GuideContent.class));
    }
}
