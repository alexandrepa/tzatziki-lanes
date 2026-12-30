package com.decathlon.tzatziki.lanes.standalone;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;

import java.util.List;

@SpringBootApplication
public class StandaloneApplication {

    public static void main(String[] args) {
        SpringApplication.run(StandaloneApplication.class, args);
    }

    @RestController
    static class Users {

        private final JdbcTemplate database;
        private final RestTemplate greetings = new RestTemplate();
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
            return greetings.getForObject("http://localhost:" + StandaloneMocks.PORT + "/greeting", String.class);
        }

        @KafkaListener(topics = "users", groupId = "users")
        void receive(String name) {
            create(name);
        }
    }
}
