package com.decathlon.tzatziki.lanes.spring.mongodb;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import lanes.atlas.LaneSearchIndexes;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.testcontainers.mongodb.MongoDBAtlasLocalContainer;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LaneSearchIndexesTest {

    @Test
    void the_search_indexes_are_copied_and_queryable() {
        try (MongoDBAtlasLocalContainer atlas = new MongoDBAtlasLocalContainer("mongodb/mongodb-atlas-local:8.0")) {
            atlas.start();
            try (MongoClient client = MongoClients.create(atlas.getConnectionString())) {
                MongoCollection<Document> source = client.getDatabase("app").getCollection("users");
                source.insertOne(new Document("firstName", "Yoda"));
                Document definition = Document.parse("{mappings: {dynamic: false, fields: {firstName: {type: 'string'}}}}");
                source.createSearchIndex("names", definition);

                MongoDatabase lane = client.getDatabase("app_lane2");
                lane.getCollection("users").insertOne(new Document("firstName", "Luke"));
                new LaneSearchIndexes().initialize(2, client.getDatabase("app"), lane);

                assertThat(lane.getCollection("users").aggregate(List.of(
                        Document.parse("{$search: {index: 'names', text: {query: 'luke', path: 'firstName'}}}"))))
                        .extracting(user -> user.getString("firstName")).containsExactly("Luke");
            }
        }
    }
}
