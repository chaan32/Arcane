package com.arcane.Arcane.web.Admin.service;

import com.arcane.Arcane.web.Admin.dto.DatabaseInventory;
import com.arcane.Arcane.web.Admin.dto.DatabaseInventory.Entry;
import com.arcane.Arcane.web.Admin.dto.DatabaseInventory.Store;
import com.mongodb.client.model.CountOptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
@Slf4j
public class DatabaseInventoryService {
    private static final int QUERY_TIMEOUT_SECONDS = 3;
    private final JdbcTemplate jdbc;
    private final MongoTemplate mongo;

    // 테이블마다 COUNT(*)를 전부 세는 무거운 조회라 짧게 캐시한다. 동시에 들어온 요청은 한 번만 계산한다.
    private static final Duration CACHE_TTL = Duration.ofSeconds(30);
    private DatabaseInventory cached;

    public synchronized DatabaseInventory read() {
        if (cached != null && Duration.between(cached.checkedAt(), Instant.now()).compareTo(CACHE_TTL) < 0) {
            return cached;
        }
        Store mysql = readMysql();
        Store mongodb = readMongo();
        DatabaseInventory inventory = new DatabaseInventory(Instant.now(), mysql, mongodb);
        // 연결 실패나 일부 집계 실패는 캐시하지 않아 복구되면 바로 반영된다
        cached = mysql.available() && mongodb.available() && complete(mysql) && complete(mongodb) ? inventory : null;
        return inventory;
    }

    private static boolean complete(Store store) {
        return store.entries().stream().allMatch(entry -> entry.count() != null);
    }

    private Store readMysql() {
        try {
            return jdbc.execute((ConnectionCallback<Store>) connection -> {
                List<String> names = new ArrayList<>();
                try (Statement statement = connection.createStatement()) {
                    statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
                    try (var rows = statement.executeQuery("""
                            SELECT TABLE_NAME FROM information_schema.TABLES
                            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE'
                            ORDER BY TABLE_NAME
                            """)) {
                        while (rows.next()) names.add(rows.getString(1));
                    }
                }

                List<Entry> counts = new ArrayList<>(names.size());
                try (Statement statement = connection.createStatement()) {
                    statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
                    for (String name : names) counts.add(countTable(statement, name));
                }
                return new Store(true, counts);
            });
        } catch (RuntimeException failure) {
            log.warn("MySQL inventory unavailable", failure);
            return new Store(false, List.of());
        }
    }

    private Entry countTable(Statement statement, String name) {
        // Use only identifiers enumerated from the application's own schema,
        // and quote them for MySQL (including any embedded backticks).
        String quoted = "`" + name.replace("`", "``") + "`";
        try (var rows = statement.executeQuery("SELECT COUNT(*) FROM " + quoted)) {
            if (rows.next()) return new Entry(name, rows.getLong(1));
        } catch (SQLException failure) {
            log.warn("Unable to count MySQL table {}", name, failure);
        }
        return new Entry(name, null);
    }

    private Store readMongo() {
        try {
            List<Entry> counts = mongo.getCollectionNames().stream()
                    .filter(name -> !name.startsWith("system."))
                    .sorted()
                    .map(this::countCollection)
                    .toList();
            return new Store(true, counts);
        } catch (RuntimeException failure) {
            log.warn("MongoDB inventory unavailable", failure);
            return new Store(false, List.of());
        }
    }

    private Entry countCollection(String name) {
        try {
            long count = mongo.getCollection(name).countDocuments(new Document(),
                    new CountOptions().maxTime(QUERY_TIMEOUT_SECONDS, TimeUnit.SECONDS));
            return new Entry(name, count);
        } catch (RuntimeException failure) {
            log.warn("Unable to count MongoDB collection {}", name, failure);
            return new Entry(name, null);
        }
    }
}
