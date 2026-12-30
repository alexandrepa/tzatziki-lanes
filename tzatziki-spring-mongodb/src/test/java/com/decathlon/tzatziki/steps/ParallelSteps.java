package com.decathlon.tzatziki.steps;

import com.decathlon.tzatziki.app.user.User;
import com.decathlon.tzatziki.lanes.spring.mongodb.LaneMongoBeanPostProcessor;
import com.decathlon.tzatziki.lanes.spring.mongodb.LaneMongoInitializer;
import com.decathlon.tzatziki.lanes.Lane;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoDatabase;
import io.cucumber.java.After;
import io.cucumber.java.AfterAll;
import io.cucumber.java.Before;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.bson.Document;
import org.springframework.aop.framework.AopProxyUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

public class ParallelSteps {

    private static final AtomicInteger RUNNING = new AtomicInteger();
    private static final AtomicInteger MAX_RUNNING = new AtomicInteger();

    @Autowired
    private MongoTemplate template;
    @Autowired
    private MongoDatabaseFactory factory;
    @Autowired
    private MongoClient client;

    @Before
    public void before() {
        MAX_RUNNING.accumulateAndGet(RUNNING.incrementAndGet(), Math::max);
    }

    @After
    public void after() {
        RUNNING.decrementAndGet();
    }

    @AfterAll
    public static void the_scenarios_have_really_been_executed_in_parallel() {
        assertThat(MAX_RUNNING).hasValue(Lane.count());
    }

    @When("the user {string} is saved in a transaction that is rolled back")
    public void the_user_is_saved_in_a_transaction_that_is_rolled_back(String firstName) {
        new TransactionTemplate(new MongoTransactionManager(factory)).executeWithoutResult(status -> {
            save(template, firstName);
            assertThat(template.findAll(User.class)).extracting(User::getFirstName).contains(firstName);
            status.setRollbackOnly();
        });
    }

    @Then("a thread that belongs to no scenario can't access the mongo database")
    public void a_thread_that_belongs_to_no_scenario_is_rejected() {
        FutureTask<?> task = new FutureTask<>(() -> template.findAll(User.class));
        new Thread(task).start();
        assertThatThrownBy(task::get).hasMessageContaining("belongs to no scenario");
    }

    @Then("the mongo client gives the database of the lane, that contains only the user {string}")
    public void the_mongo_client_gives_the_database_of_the_lane(String firstName) {
        // the name the application has in its configuration
        String name = template.getDb().getName().replaceAll("_lane\\d+$", "");
        MongoDatabase database = client.getDatabase(name);

        assertThat(database.getName()).isEqualTo(name + "_lane" + Lane.current());
        assertThat(client.getDatabase(database.getName()).getName()).isEqualTo(database.getName());
        assertThat(client.getDatabase("admin").getName()).isEqualTo("admin");
        assertThat(database.getCollection(template.getCollectionName(User.class)).find())
                .extracting(user -> user.getString("firstName")).containsExactly(firstName);
    }

    @Then("the lanes start with the documents and the indexes created by the application")
    public void the_lanes_start_with_the_documents_and_the_indexes_created_by_the_application() {
        MongoClient notRouted = (MongoClient) AopProxyUtils.getSingletonTarget(client);
        MongoTemplate original = new MongoTemplate(notRouted, "startup");
        save(original, "Yoda");
        original.indexOps(User.class).createIndex(new Index("firstName", Sort.Direction.ASC).unique());

        MongoTemplate routed = new MongoTemplate(notRouted, "startup");
        LaneMongoInitializer initializer = (lane, source, target) -> target.getCollection("initialized")
                .insertOne(new Document("lane", lane).append("users", source.getCollection(template.getCollectionName(User.class)).countDocuments()));
        LaneMongoBeanPostProcessor postProcessor = new LaneMongoBeanPostProcessor();
        postProcessor.setBeanFactory(new StaticListableBeanFactory(Map.of("initializer", initializer)));
        postProcessor.postProcessAfterInitialization(routed, "template");

        assertThat(routed.getDb().getName()).isEqualTo("startup_lane" + Lane.current());
        assertThat(routed.findAll(User.class)).extracting(User::getFirstName).containsExactly("Yoda");
        assertThatThrownBy(() -> save(routed, "Yoda")).isInstanceOf(DuplicateKeyException.class);
        assertThat(routed.getCollection("initialized").find()).extracting(document -> document.getInteger("lane"), document -> document.getLong("users"))
                .containsExactly(tuple(Lane.current(), 1L));
        routed.remove(new Query(), User.class);
        assertThat(original.findAll(User.class)).hasSize(1);
    }

    private static void save(MongoTemplate template, String firstName) {
        User user = new User();
        user.setFirstName(firstName);
        template.save(user);
    }
}
