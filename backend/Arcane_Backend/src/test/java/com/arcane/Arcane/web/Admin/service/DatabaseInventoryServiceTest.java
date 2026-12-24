package com.arcane.Arcane.web.Admin.service;

import com.arcane.Arcane.web.Admin.dto.DatabaseInventory.Entry;
import com.arcane.Arcane.web.Admin.dto.DatabaseInventory.Store;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DatabaseInventoryServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final MongoTemplate mongo = mock(MongoTemplate.class);
    private final DatabaseInventoryService service = new DatabaseInventoryService(jdbc, mongo);

    @Test
    void reusesCompleteResultWithinTtl() {
        when(jdbc.execute(any(ConnectionCallback.class))).thenReturn(new Store(true, List.of(new Entry("t", 1L))));
        when(mongo.getCollectionNames()).thenReturn(java.util.Set.of());

        assertSame(service.read(), service.read());
        verify(jdbc, times(1)).execute(any(ConnectionCallback.class));
    }

    @Test
    void doesNotCacheUnavailableStore() {
        when(jdbc.execute(any(ConnectionCallback.class))).thenThrow(new IllegalStateException("down"));
        when(mongo.getCollectionNames()).thenReturn(java.util.Set.of());

        service.read();
        service.read();
        verify(jdbc, times(2)).execute(any(ConnectionCallback.class));
    }
}
