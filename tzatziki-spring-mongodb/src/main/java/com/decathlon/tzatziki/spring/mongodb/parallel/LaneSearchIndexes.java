package com.decathlon.tzatziki.spring.mongodb.parallel;

import com.mongodb.MongoCommandException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * The indexes of Atlas Search are not listed with the other ones, and are built asynchronously.
 */
@Slf4j
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class LaneSearchIndexes {

    private static final Duration TIMEOUT = Duration.ofMinutes(1);

    static void copy(MongoCollection<Document> source, MongoDatabase target, String name) {
        List<Document> indexes = of(source).stream()
                .map(index -> {
                    Document copy = new Document("name", index.get("name")).append("definition", index.get("latestDefinition"));
                    if (index.containsKey("type")) {
                        copy.append("type", index.get("type"));
                    }
                    return copy;
                })
                .toList();
        if (!indexes.isEmpty()) {
            target.runCommand(new Document("createSearchIndexes", name).append("indexes", indexes));
            waitUntilQueryable(target.getCollection(name), indexes.size());
        }
    }

    private static void waitUntilQueryable(MongoCollection<Document> collection, int expected) {
        Instant end = Instant.now().plus(TIMEOUT);
        while (of(collection).stream().filter(index -> index.getBoolean("queryable", false)).count() < expected) {
            if (Instant.now().isAfter(end)) {
                log.warn("the search indexes of {} are still not queryable after {}", collection.getNamespace(), TIMEOUT);
                return;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static List<Document> of(MongoCollection<Document> collection) {
        try {
            return collection.aggregate(List.of(new Document("$listSearchIndexes", new Document()))).into(new ArrayList<>());
        } catch (MongoCommandException e) {
            // only Atlas supports them
            log.debug("no search index in {}", collection.getNamespace(), e);
            return List.of();
        }
    }
}
