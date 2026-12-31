Tzatziki Lanes Library
======

## Description

This module runs the scenarios of any Cucumber project in parallel on the same application, even if the project uses none of
the steps of Tzatziki. Each scenario runs in a *lane*, which has its own copy of what the application shares.

It is experimental, and disabled until you choose a number of lanes.

There are two dependencies, and you only need one of them:

- `tzatziki-lanes-spring`, for a Spring application. It isolates the beans, threads, HTTP calls, SQL and Mongo databases, Kafka
  and Redis
- `tzatziki-lanes`, without Spring. It gives a lane to each scenario, and your project isolates the rest

If you already use the steps of Tzatziki, you have nothing to add: `tzatziki-spring` brings them.

## Get started with this module

| | Supported versions |
|---|---|
| Java | 17 or later |
| Spring Boot | 3.0 or later |
| Cucumber | 7.0 or later |
| JUnit | 5.9 or later, or the one that your version of Cucumber needs: 5.13 for Cucumber 7.34, 6.1 for Cucumber 8 |
| Byte Buddy | the one of your version of Spring Boot, as long as it supports your version of Java: the one of Spring Boot 3.0 stops at Java 20 |

The versions stay the ones of your project. The combinations are tested with
[this project](spring/src/it/compatibility/pom.xml), which also lets you try yours.

```xml
<dependency>
    <groupId>com.decathlon.tzatziki</groupId>
    <artifactId>tzatziki-lanes-spring</artifactId>
    <version>${tzatziki.version}</version>
    <scope>test</scope>
</dependency>
```

Then set the number of lanes in `src/test/resources/junit-platform.properties`:

```properties
tzatziki.parallel.lanes=4
```

There is nothing to add to your glue. An integration, such as the one of Kafka, is only enabled when your project has the
corresponding library.

What each lane gets, the beans to list in `tzatziki.parallel.beans`, `@isolated`, `@SharedResource` and the limits are described in
[tzatziki-spring](../tzatziki-spring/README.md#running-the-scenarios-in-parallel-experimental). The lines about the steps of
Tzatziki don't concern you.

The [tzatziki-lanes skill](../skills/tzatziki-lanes/SKILL.md) lets an agent do the whole adaptation of a project: it contains the list
of what to look for, and what to do for each item.

## What your project has to do

The steps of Tzatziki do the following by themselves. With your own steps:

- **Clean the data before each scenario**, in a `@Before`. The database of the lane is the one of the current thread, so your
  `JdbcTemplate` or repositories are enough. The next scenario of a lane isn't always the next one of the file, so a scenario
  can't rely on the data of a previous one
- **Keep the state of your steps per lane**: replace the static fields by a `LaneLocal`, and list your stateful test beans in
  `tzatziki.parallel.beans`, or annotate them with `@ScenarioScope`
- **Have one mock server per lane**, as described below
- With Kafka, add `spring-kafka-test`, which starts the brokers of the additional lanes, or
  [provide them](../tzatziki-spring-kafka/README.md#running-the-scenarios-in-parallel-experimental). For a client that you create
  yourself, use `LaneBrokers.of(bootstrapServers)`
- With a database other than PostgreSQL, declare a
  [LaneDataSourceFactory](../tzatziki-spring-jpa/README.md#running-the-scenarios-in-parallel-experimental)

### What isn't part of the library

The library only isolates what most Spring projects have. These adaptations are to be copied in the projects that need them:

- [RabbitMQ](../skills/tzatziki-lanes/references/rabbitmq.md)
- [Quartz](../skills/tzatziki-lanes/references/quartz.md)
- [Spring Batch](../skills/tzatziki-lanes/references/spring-batch.md)
- [the stateful beans that create a filter or a function when the application starts](../skills/tzatziki-lanes/references/factories.md),
  such as the filter factories of Spring Cloud Gateway
- [Liquibase 4, when it is called while the scenarios run](../skills/tzatziki-lanes/references/liquibase.md)
- [the search indexes of MongoDB Atlas](../skills/tzatziki-lanes/references/mongodb-atlas-search.md)
- [any other resource](../skills/tzatziki-lanes/references/other-resources.md)

### HTTP mocks

Start one server per lane, whatever the library, and declare the port that the application calls:

```java
public class Mocks {

    private static final LaneLocal<WireMockServer> SERVERS = new LaneLocal<>(() -> {
        WireMockServer server = new WireMockServer(LaneServers.listeningPort(4554));
        server.start();
        return server;
    });

    static {
        // the application is still configured with http://localhost:4554
        LaneServers.route(4554, () -> SERVERS.get().port());
    }
}
```

The calls to this port are sent to the server of the lane. `listeningPort` gives a free port to each of them, or this port when
the scenarios run one by one. The supported clients are listed in the
[limits](../tzatziki-spring/README.md#limits).

## Without Spring

With `tzatziki-lanes` only, the lane is bound to the thread of the scenario:

- `Lane.current()` is its number, from 1, to choose a database, a port or a directory
- `LaneLocal` holds a value per lane
- `Lane.wrap(...)` carries the lane to another thread
- a `LaneListener`, declared in `META-INF/services`, is called before the first hook of each scenario
