---
name: tzatziki-lanes
description: >
  Adapts an existing Cucumber project (Java or Kotlin, Spring or not) so that its scenarios run in parallel on the same
  application with Tzatziki lanes (tzatziki-lanes, tzatziki-lanes-spring). Use this skill when a user wants to speed up a
  Cucumber suite, run scenarios in parallel, set tzatziki.parallel.lanes, or fix scenarios that fail or become flaky once
  they run in parallel. It contains the list of adaptations to look for: SQL databases other than PostgreSQL, Liquibase,
  Atlas Search, RabbitMQ, Quartz, Spring Batch, HTTP mocks, shared state, and how to isolate any other resource.
---

# Run the scenarios of a Cucumber project in parallel

Each scenario runs in a *lane*: a slot, numbered from 1, with its own copy of what the application shares. The library isolates
what most Spring projects have. Your job is to find what remains shared in this project, and to isolate it with the smallest
change, in the test code.

## Principles

1. **Compare with the original.** Without the serial result of the untouched project, you can't tell a failure of the lanes
   from one that was already there.
2. **Read the inventory before running.** A shared resource rarely fails at each run. Go through the whole list below with the
   code, instead of waiting for a failure to reveal each item.
3. **Never hide a failure.** Don't add retries, longer timeouts or `@ignore`, and don't weaken an assertion. `@isolated` is only
   for what is really shared by the whole JVM: say which scenarios have it, and why.
4. **Change the tests, not the application.** If only a change in the application would work, explain it and ask.
5. **One adaptation at a time**, only for what the project uses. Don't copy a template just in case.

## Workflow

### 1. Measure the original project

Run the suite as it is. Note the number of scenarios, the failures and the time, and how much of it is the startup of the
application. If the startup is most of it, tell the user now: the lanes only speed up the scenarios.

### 2. Add the lanes

- Spring application: `com.decathlon.tzatziki:tzatziki-lanes-spring`, in the test scope
- without Spring: `com.decathlon.tzatziki:tzatziki-lanes`
- a project that already uses `tzatziki-spring` has nothing to add

Needs Java 17, Cucumber 7.0, JUnit 5.9 and Spring Boot 3.0 or later (the steps of Tzatziki themselves need Cucumber 8.1 and
JUnit 6.1). Keep the versions of the project, and check that the dependency hasn't changed them: see
[build-and-jvm.md](references/build-and-jvm.md).

Set `tzatziki.parallel.lanes=1` in `src/test/resources/junit-platform.properties`, and check that the result is the one of step 1.

### 3. Make the inventory

Search the whole project, tests and application, for each line. Write the result as a table for the user: what was found, where,
and what you will do.

| Look for | Isolated by the library | What you have to do |
|---|---|---|
| PostgreSQL with HikariCP | yes, a clone per lane | [the rights to clone it](references/sql-databases.md#postgresql), if its user is neither a superuser nor allowed to create databases |
| another SQL database or pool: MySQL, MariaDB, SQL Server, Oracle, H2 | no, the startup fails | [sql-databases.md](references/sql-databases.md) |
| data that a scenario expects from a previous one, no cleaning in a `@Before` | no | [shared-state.md](references/shared-state.md) |
| `liquibase` called while the scenarios run (a schema per tenant…), in version 4 | no | [liquibase.md](references/liquibase.md) |
| MongoDB through Spring Data or a `MongoClient` bean | yes, a copy per lane | nothing |
| `$search`, `createSearchIndex`, `mongodb-atlas-local` | no | [mongodb-atlas-search.md](references/mongodb-atlas-search.md) |
| `spring-rabbit`, `@RabbitListener`, `RabbitTemplate` | no | [rabbitmq.md](references/rabbitmq.md) |
| Spring Kafka | yes, a broker per lane | add `spring-kafka-test`, or give a broker per lane with `tzatziki.parallel.kafka.bootstrap-servers`; wrap the address given to a client created by hand in `LaneBrokers.of(...)`; go to the end of the topics before each scenario |
| WireMock, MockServer, MockWebServer, or any mock server started by the tests | only the ones of `tzatziki-http` | [http-mocks.md](references/http-mocks.md) |
| `@MockitoBean`, `@MockBean`, `@SpyBean` | yes | nothing |
| `spring-boot-starter-quartz`, `SchedulerFactoryBean` | no | [quartz.md](references/quartz.md) |
| `spring-batch-core`, `@EnableBatchProcessing` | no | [spring-batch.md](references/spring-batch.md) |
| a filter factory of Spring Cloud Gateway, or another stateful bean that creates a filter or a function at startup | no | [factories.md](references/factories.md) |
| Redis through Lettuce, Spring caches | yes | nothing; Redis needs a standalone server and has 16 databases by default, hence 15 lanes |
| static fields, singletons that hold the state of a scenario, `Clock` or fake adapters that can be changed | no | [shared-state.md](references/shared-state.md) |
| `new Thread(`, `parallelStream()`, `PriorityBlockingQueue` | no | carry the lane with `Lane.wrap(...)`, or use `stream()` |
| SQS, S3, Elasticsearch, JMS, files, fixed ports, anything else outside of the JVM | no | [other-resources.md](references/other-resources.md) |
| `System.setProperty`, environment variables, `Locale.setDefault`, another application started by a step | no | tag the scenarios `@isolated` |
| `@DirtiesContext`, several Spring contexts, lazy initialization | not supported | tell the user before going further |

### 4. Adapt

Apply the reference of each line, one at a time, and run the suite with one lane after each: it has to keep the result of step 1.

### 5. Run with several lanes

1. Run with 4 lanes. Compare the failures with step 1, name by name.
2. For each new failure, run the scenario alone (`-Dcucumber.filter.name=...`). If it fails alone, it relied on another one: give
   it its own data. If not, something is still shared: find it with the table below.
3. Once green, run it twice more: an isolation problem might only show from time to time.
4. Measure with 4 then 8 lanes and keep the fastest. They share the CPU with the containers.

| Symptom | Usual cause |
|---|---|
| `belongs to no scenario` | a thread without a lane: `new Thread`, a pool that isn't supported, a message listener |
| the data of another scenario is found | a static field, a stateful singleton, or a resource that isn't isolated |
| a message never arrives, or arrives twice | a queue shared by the lanes |
| `couldn't clone the database` | the user of the pool can't create a database: [sql-databases.md](references/sql-databases.md#postgresql) |
| a mock isn't called, or `404` from the mock server | the server isn't routed by `LaneServers` |
| only the first scenarios fail | the lanes copy a database that lane 1 is already using |
| `can't be isolated to run the scenarios in parallel` | the message names the bean: follow it |
| hardly faster, high CPU | full garbage collections or a small code cache: [build-and-jvm.md](references/build-and-jvm.md) |
| hardly faster, low CPU | the scenarios wait for the same resource, `@isolated` or `@SharedResource` ones, or a slow cleaning of the database |

### 6. Report

Give the user the time before and after for each number of lanes, the adaptations made, the scenarios that are `@isolated` and
why, the failures that were already there, and what you haven't verified.

## Templates

`assets/` contains the Java files that some references ask you to copy. The tests of Tzatziki compile and run these very files.
Copy them in the test sources of the project and adapt their package.
