# Isolate any other resource

For something that has no reference of its own (SQS, S3, Elasticsearch, JMS, SFTP…), choose the first solution that fits:

1. **A copy per lane, chosen where the application gets its client.** List the bean of the client, and those that hold it if they aren't
   proxies, in `tzatziki.parallel.beans`. The factory method is then called once per lane, from a scenario of this lane:
   ```java
   @Bean
   SearchClient searchClient(SearchContainers containers) {
       // LaneLocal<Container>: one container per lane, started on demand
       return new SearchClient(containers.get().getUrl());
   }
   ```
   It suits what the application only calls.
2. **Another name per lane on the same server**, when the application asks a bean for the name of the bucket, the index or the
   directory: `name + "-lane-" + Lane.current()`. It is lighter than a server per lane.
3. **One scenario at a time**: annotate the class of steps with `@SharedResource`. The scenarios that use one of its steps run one after the
   other, while the others go on. It isn't enough if the application reads the resource by itself, in its own threads.
4. **`@isolated`**: the scenario runs alone. It is always right, and slow if there are many of them.

## When the application listens to the resource

A listener (SQS, JMS, a watched directory) works in a thread that belongs to no scenario. There has to be one listener per lane,
and its thread has to carry the lane:

```java
executor.submit(Lane.wrap(() -> poll(queueOfTheLane)));
```

If the library doesn't let you create one listener per lane from the tests, choose 4, and tell the user what a real isolation would need.

## Where to plug in

| Moment | What to use |
|---|---|
| the start of each scenario, before the hooks, in its lane | a `LaneListener`, declared in `META-INF/services/com.decathlon.tzatziki.lanes.LaneListener` |
| before the beans are created | a `ContextCustomizerFactory` in `META-INF/spring.factories`, limited to the scenarios by `LaneContextCustomizerFactory.concerns(testClass)`: see [the one of RabbitMQ](../assets/rabbitmq/LaneRabbitContextCustomizerFactory.java) |
| each bean, to wrap it | a `BeanPostProcessor`, declared by a `static` `@Bean` method in the configuration of the tests |
| the creation of the database of a lane | `LaneDataSourceFactory` or `LaneMongoInitializer` |
| the end of the application | `@PreDestroy` in a test bean: stop what each lane has started |

`Lane.isBound()` is false while the application starts and when the scenarios run one by one: keep the original resource then.

**Check:** write a scenario outline with about 10 examples, each writing its own value and reading back only this one. Without the
adaptation it has to fail with 4 lanes, otherwise it proves nothing.
