package lanes.atlas;

import com.decathlon.tzatziki.lanes.spring.mongodb.LaneMongoInitializer;
import com.mongodb.MongoCommandException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Copies the indexes of Atlas Search in the database of each lane: they are not listed with the other ones, and are built
 * asynchronously. To be declared as a bean in the configuration of the tests.
 */
public class LaneSearchIndexes implements LaneMongoInitializer {

    private static final Logger log = LoggerFactory.getLogger(LaneSearchIndexes.class);

    private static final Duration TIMEOUT = Duration.ofMinutes(1);

    @Override
    public void initialize(int lane, MongoDatabase original, MongoDatabase ofTheLane) {
        for (String name : ofTheLane.listCollectionNames()) {
            copy(original.getCollection(name), ofTheLane, name);
        }
    }

    private static void copy(MongoCollection<Document> source, MongoDatabase target, String name) {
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
