package com.decathlon.tzatziki.lanes.standalone;

import com.decathlon.tzatziki.lanes.Lane;
import io.cucumber.java.Before;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import io.cucumber.spring.CucumberContextConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@CucumberContextConfiguration
@SpringBootTest(classes = StandaloneApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EmbeddedKafka(partitions = 1, topics = "users", bootstrapServersProperty = "spring.kafka.bootstrap-servers")
public class StandaloneSteps {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    private static final CyclicBarrier ALL_THE_LANES = new CyclicBarrier(Lane.count());
    private static final Set<Integer> RUNNING = ConcurrentHashMap.newKeySet();

    @Autowired
    private JdbcTemplate database;
    @Autowired
    private KafkaTemplate<String, String> kafka;
    @LocalServerPort
    private int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        POSTGRES.start();
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    // the project cleans its own data, before the first hook of which the lane has to be known
    @Before(order = Integer.MIN_VALUE + 1)
    public void clean() {
        assertThat(Lane.isBound()).isTrue();
        database.update("delete from users");
    }

    @Given("all the lanes are running a scenario")
    public void all_the_lanes_are_running_a_scenario() throws Exception {
        RUNNING.add(Lane.current());
        ALL_THE_LANES.await(1, TimeUnit.MINUTES);
        assertThat(RUNNING).hasSize(Lane.count());
    }

    @Given("the greeting is mocked with {word}")
    public void the_greeting_is_mocked(String greeting) {
        StandaloneMocks.ofTheLane().willAnswer(greeting);
    }

    @When("the user {word} is created")
    public void the_user_is_created(String name) {
        application().post().uri("/users").contentType(MediaType.TEXT_PLAIN).body(name).retrieve().toBodilessEntity();
    }

    @When("the user {word} is published")
    public void the_user_is_published(String name) {
        kafka.send("users", name).join();
    }

    @Then("the only user is {word}")
    public void the_only_user_is(String name) {
        await().pollInSameThread().atMost(30, TimeUnit.SECONDS)
                .untilAsserted(() -> assertThat(get("/users")).isEqualTo("[\"%s\"]".formatted(name)));
        assertThat(get("/latest")).isEqualTo(name);
    }

    @Then("the greeting is {word}")
    public void the_greeting_is(String greeting) {
        assertThat(get("/greeting")).isEqualTo(greeting);
    }

    @Then("this scenario is alone")
    public void this_scenario_is_alone() {
        assertThat(Lane.isAlone()).isTrue();
    }

    private String get(String path) {
        return application().get().uri(path).retrieve().body(String.class);
    }

    private RestClient application() {
        return RestClient.create("http://localhost:" + port);
    }
}
