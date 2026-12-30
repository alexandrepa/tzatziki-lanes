# RabbitMQ with Spring

**Why:** the lanes share the exchanges and the queues, so a message sent by a scenario may be received by the listener of another
one. The threads of the listeners also belong to no lane, so their access to the database is refused.

## First choice: few scenarios use it

If only a few scenarios send or receive messages, tag them `@isolated` and stop here: they run alone.

`@SharedResource` on the steps isn't enough when the application has `@RabbitListener` methods, since their threads have no lane.

## Otherwise: exchanges and queues per lane

1. Copy [LaneRabbit.java](../assets/rabbitmq/LaneRabbit.java) and
   [LaneRabbitContextCustomizerFactory.java](../assets/rabbitmq/LaneRabbitContextCustomizerFactory.java) in the test sources, and adapt their
   package.
2. Declare the factory in `src/test/resources/META-INF/spring.factories`, with its package:
   ```properties
   org.springframework.test.context.ContextCustomizerFactory=lanes.rabbitmq.LaneRabbitContextCustomizerFactory
   ```
   If the file already has this key, add the class to its value, separated by a comma.
3. `byte-buddy` and `byte-buddy-agent` have to be in the test classpath: they come with Mockito.

On the server, the names are followed by `.tzatziki-lane-<n>`. The application and the steps only see the original ones, and each
`@RabbitListener` has its own consumers in each lane.

These files change internal methods of Spring AMQP. They are tested with the version of Spring Boot that Tzatziki uses: if a type or
a method isn't found in the project's version, compare with the source of its `SimpleMessageListenerContainer` and
`DirectMessageListenerContainer`, and adapt the matchers.

## Limits

- The exchanges whose name starts with `amq.` stay shared, and the `x-death` headers contain the names of the server.
- A queue that isn't declared by a bean has to be declared by the scenario.
- A client that calls the management API of RabbitMQ sees the names of the server.
- Tag `@isolated` a scenario that stops a listener or resets the connections.

**Check:** several examples of a scenario outline that send a different message to the same queue at the same time, each reading only its
own.
