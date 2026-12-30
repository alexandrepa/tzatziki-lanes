package com.decathlon.tzatziki.lanes.standalone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.data.mongodb.autoconfigure.DataMongoAutoConfiguration;
import org.springframework.boot.mongodb.autoconfigure.MongoAutoConfiguration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.util.List;

@SpringBootApplication(exclude = {MongoAutoConfiguration.class, DataMongoAutoConfiguration.class})
public class StandaloneApplication {

    public static void main(String[] args) {
        SpringApplication.run(StandaloneApplication.class, args);
    }

    @RestController
    static class Users {

        private final JdbcTemplate database;
        private final RestClient greetings = RestClient.create("http://localhost:" + StandaloneMocks.PORT);
        // a state shared by all the requests, listed in tzatziki.parallel.beans
        private String latest;

        Users(JdbcTemplate database) {
            this.database = database;
        }

        // the same id in every scenario
        @PostMapping("/users")
        void create(@RequestBody String name) {
            database.update("insert into users(id, name) values (1, ?)", name);
            latest = name;
        }

        @GetMapping("/users")
        List<String> all() {
            return database.queryForList("select name from users", String.class);
        }

        @GetMapping("/latest")
        String latest() {
            return latest;
        }

        @GetMapping("/greeting")
        String greeting() {
            return greetings.get().uri("/greeting").retrieve().body(String.class);
        }

        @KafkaListener(topics = "users", groupId = "users")
        void receive(String name) {
            create(name);
        }
    }
}
