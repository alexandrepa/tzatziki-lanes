package lanes.rabbitmq;

import com.decathlon.tzatziki.lanes.Lane;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Consumer;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.ShutdownSignalException;
import net.bytebuddy.agent.ByteBuddyAgent;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.implementation.bytecode.assign.Assigner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.DirectReplyToMessageListenerContainer;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Pattern;

import static net.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;
import static net.bytebuddy.matcher.ElementMatchers.takesNoArguments;

/**
 * Gives each lane its own exchanges and queues of the RabbitMQ server, and its own consumers of the listeners. Their names are
 * only different for the server: neither the application nor the steps see it.
 */
public final class LaneRabbit {

    private static final Logger LOGGER = LoggerFactory.getLogger(LaneRabbit.class);
    private static final String SUFFIX = ".tzatziki-lane-";
    private static final Pattern SUFFIXED = Pattern.compile("(.+)\\.tzatziki-lane-\\d+", Pattern.DOTALL);
    private static final String SERVER_PREFIX = "amq.";
    private static final String DEAD_LETTER_EXCHANGE = "x-dead-letter-exchange";
    private static final String DEAD_LETTER_ROUTING_KEY = "x-dead-letter-routing-key";
    private static final String ALTERNATE_EXCHANGE = "alternate-exchange";
    private static final String LISTENER_PACKAGE = "org.springframework.amqp.rabbit.listener.";

    /**
     * the lane of the listeners started by a scenario, or {@link Lane#NONE} for the ones of the application, which are in all of them
     */
    private static final Map<Object, Integer> LANE_OF_LISTENERS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Object, Integer> LANE_OF_CONSUMERS = Collections.synchronizedMap(new WeakHashMap<>());
    /**
     * the number of consumers already created by the current thread, that is starting a listener
     */
    private static final ThreadLocal<Integer> CREATED = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> DECLARING = new ThreadLocal<>();

    private static boolean installed = false;

    private LaneRabbit() {
    }

    static synchronized void install() {
        if (installed) {
            return;
        }
        // loaded before the agent, which would otherwise load it again while transforming it, since an advice refers to it
        Class<?> loaded = RabbitAdmin.class;
        LOGGER.debug("the lanes isolate the exchanges and the queues of {}", loaded);
        new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(AgentBuilder.RedefinitionStrategy.Listener.ErrorEscalating.FAIL_FAST)
                .type(named("com.rabbitmq.client.impl.ChannelN"))
                .transform((builder, type, classLoader, module, domain) -> builder
                        .visit(Advice.to(NamesAdvice.class).on(isPublic().and(takesArgument(0, String.class)).and(namedOneOf(
                                "exchangeDeclare", "exchangeDeclareNoWait", "exchangeDeclarePassive", "exchangeDelete", "exchangeDeleteNoWait",
                                "exchangeBind", "exchangeBindNoWait", "exchangeUnbind", "exchangeUnbindNoWait",
                                "queueDeclare", "queueDeclareNoWait", "queueDeclarePassive", "queueDelete", "queueDeleteNoWait",
                                "queueBind", "queueBindNoWait", "queueUnbind", "queuePurge", "messageCount", "consumerCount",
                                "basicPublish", "basicGet", "basicConsume")))))
                .type(named("com.rabbitmq.client.Envelope").or(named("com.rabbitmq.client.Return")))
                .transform((builder, type, classLoader, module, domain) -> builder
                        .visit(Advice.to(OriginalNamesAdvice.class).on(isConstructor())))
                .type(named("com.rabbitmq.client.impl.AMQImpl$Queue$DeclareOk"))
                .transform((builder, type, classLoader, module, domain) -> builder
                        .visit(Advice.to(OriginalNameAdvice.class).on(isConstructor().and(takesArgument(0, String.class)))))
                .type(named("org.springframework.amqp.rabbit.core.RabbitAdmin"))
                .transform((builder, type, classLoader, module, domain) -> builder
                        .visit(Advice.to(DeclareAdvice.class).on(named("initialize").and(takesNoArguments()))))
                .type(named(LISTENER_PACKAGE + "SimpleMessageListenerContainer"))
                .transform((builder, type, classLoader, module, domain) -> builder
                        .visit(Advice.to(StartConsumersAdvice.class).on(named("initializeConsumers")))
                        .visit(Advice.to(CreateConsumerAdvice.class).on(named("createBlockingQueueConsumer"))))
                .type(named(LISTENER_PACKAGE + "SimpleMessageListenerContainer$AsyncMessageProcessingConsumer"))
                .transform((builder, type, classLoader, module, domain) -> builder
                        .visit(Advice.to(ConsumeAdvice.class).on(named("run").and(takesNoArguments()))))
                .type(named(LISTENER_PACKAGE + "DirectMessageListenerContainer"))
                .transform((builder, type, classLoader, module, domain) -> builder
                        .visit(Advice.to(StartDirectAdvice.class).on(named("doStart")))
                        .visit(Advice.to(ConsumeDirectAdvice.class).on(named("doConsumeFromQueue").and(takesArguments(String.class, int.class)))))
                .installOn(ByteBuddyAgent.install());
        installed = true;
    }

    /**
     * @return the arguments of a method of the channel, with the exchanges and the queues of the lane
     */
    public static Object[] ofTheLane(String method, Object[] arguments) {
        if (!Lane.isBound()) {
            return arguments;
        }
        Object[] result = arguments.clone();
        String first = (String) arguments[0];
        result[0] = nameInTheLane(first);
        if ("basicPublish".equals(method)) {
            // the default exchange sends to the queue named by the routing key
            if ("".equals(first)) {
                result[1] = nameInTheLane((String) arguments[1]);
            }
            return result;
        }
        if (method.endsWith("Bind") || method.endsWith("BindNoWait") || method.endsWith("Unbind") || method.endsWith("UnbindNoWait")) {
            result[1] = nameInTheLane((String) arguments[1]);
            return result;
        }
        for (int i = 1; i < result.length; i++) {
            if (result[i] instanceof Map<?, ?> properties) {
                result[i] = propertiesInTheLane(properties);
            } else if (result[i] instanceof Consumer consumer && !(consumer instanceof LaneConsumer)) {
                result[i] = new LaneConsumer(consumer, Lane.current());
            }
        }
        return result;
    }

    private static String nameInTheLane(String name) {
        if (name == null || name.isEmpty() || name.startsWith(SERVER_PREFIX) || SUFFIXED.matcher(name).matches()) {
            return name;
        }
        return name + SUFFIX + Lane.current();
    }

    private static Map<Object, Object> propertiesInTheLane(Map<?, ?> properties) {
        Map<Object, Object> result = new HashMap<>(properties);
        result.computeIfPresent(ALTERNATE_EXCHANGE, (key, exchange) -> nameInTheLane(exchange.toString()));
        if ("".equals(result.get(DEAD_LETTER_EXCHANGE))) {
            result.computeIfPresent(DEAD_LETTER_ROUTING_KEY, (key, queue) -> nameInTheLane(queue.toString()));
        }
        result.computeIfPresent(DEAD_LETTER_EXCHANGE, (key, exchange) -> nameInTheLane(exchange.toString()));
        return result;
    }

    public static String originalName(String name) {
        if (name == null || !name.contains(SUFFIX)) {
            return name;
        }
        return SUFFIXED.matcher(name).replaceFirst("$1");
    }

    /**
     * Declares the exchanges, the queues and the bindings of the application in the other lanes.
     */
    public static void declareInTheOtherLanes(RabbitAdmin admin) {
        if (DECLARING.get() != null) {
            return;
        }
        DECLARING.set(true);
        try {
            int current = Lane.isBound() ? Lane.current() : Lane.NONE;
            for (int lane = 1; lane <= Lane.count(); lane++) {
                if (lane != current) {
                    try (Lane.Binding ignored = Lane.bind(lane)) {
                        admin.initialize();
                    }
                }
            }
        } finally {
            DECLARING.remove();
        }
    }

    /**
     * @return whether the consumers of this listener have to be multiplied by the number of lanes
     */
    private static boolean isStartedByTheApplication(AbstractMessageListenerContainer container) {
        return LANE_OF_LISTENERS.putIfAbsent(container, Lane.isBound() ? Lane.current() : Lane.NONE) == null && !Lane.isBound();
    }

    private static int laneOfListener(AbstractMessageListenerContainer container, int consumer) {
        int lane = LANE_OF_LISTENERS.getOrDefault(container, Lane.NONE);
        return lane == Lane.NONE ? consumer % Lane.count() + 1 : lane;
    }

    /**
     * Each lane has as many consumers as the listener would have. They are not added on demand, since the container doesn't
     * know which lane would need them.
     */
    public static void startConsumers(AbstractMessageListenerContainer container) {
        CREATED.set(0);
        if (isStartedByTheApplication(container)) {
            Integer maximum = (Integer) ReflectionTestUtils.getField(container, "maxConcurrentConsumers");
            int consumers = maximum != null ? maximum : (int) ReflectionTestUtils.getField(container, "concurrentConsumers");
            // not with the setters, that refuse several consumers if they are exclusive
            ReflectionTestUtils.setField(container, "concurrentConsumers", consumers * Lane.count());
            ReflectionTestUtils.setField(container, "maxConcurrentConsumers", null);
        }
    }

    public static void consumersStarted() {
        CREATED.remove();
    }

    public static void consumerCreated(AbstractMessageListenerContainer container, Object consumer) {
        Integer created = CREATED.get();
        if (created != null) {
            CREATED.set(created + 1);
            LANE_OF_CONSUMERS.put(consumer, laneOfListener(container, created));
        } else if (Lane.isBound()) {
            // it replaces the one of this thread
            LANE_OF_CONSUMERS.put(consumer, Lane.current());
        }
    }

    public static Lane.Binding consume(Object consumer) {
        Integer lane = LANE_OF_CONSUMERS.get(consumer);
        return lane == null ? null : Lane.bind(lane);
    }

    public static void startDirect(AbstractMessageListenerContainer container) {
        if (!isReplyTo(container) && isStartedByTheApplication(container)) {
            ReflectionTestUtils.setField(container, "consumersPerQueue", (int) ReflectionTestUtils.getField(container, "consumersPerQueue") * Lane.count());
        }
    }

    public static Lane.Binding consumeDirect(AbstractMessageListenerContainer container, int index) {
        return isReplyTo(container) ? null : Lane.bind(laneOfListener(container, index));
    }

    /**
     * It reads the answers to a RabbitTemplate, that finds the caller by itself.
     */
    private static boolean isReplyTo(AbstractMessageListenerContainer container) {
        return container instanceof DirectReplyToMessageListenerContainer;
    }

    /**
     * Executes a consumer in the lane of its queue, since it is called by the threads of the connection.
     */
    private record LaneConsumer(Consumer delegate, int lane) implements Consumer {

        @Override
        public void handleConsumeOk(String consumerTag) {
            inTheLane(() -> delegate.handleConsumeOk(consumerTag));
        }

        @Override
        public void handleCancelOk(String consumerTag) {
            inTheLane(() -> delegate.handleCancelOk(consumerTag));
        }

        @Override
        public void handleCancel(String consumerTag) throws IOException {
            try (Lane.Binding ignored = Lane.bind(lane)) {
                delegate.handleCancel(consumerTag);
            }
        }

        @Override
        public void handleShutdownSignal(String consumerTag, ShutdownSignalException signal) {
            inTheLane(() -> delegate.handleShutdownSignal(consumerTag, signal));
        }

        @Override
        public void handleRecoverOk(String consumerTag) {
            inTheLane(() -> delegate.handleRecoverOk(consumerTag));
        }

        @Override
        public void handleDelivery(String consumerTag, Envelope envelope, AMQP.BasicProperties properties, byte[] body) throws IOException {
            try (Lane.Binding ignored = Lane.bind(lane)) {
                delegate.handleDelivery(consumerTag, envelope, properties, body);
            }
        }

        private void inTheLane(Runnable runnable) {
            try (Lane.Binding ignored = Lane.bind(lane)) {
                runnable.run();
            }
        }
    }

    static class NamesAdvice {
        @Advice.OnMethodEnter
        static void enter(@Advice.Origin("#m") String method,
                          @Advice.AllArguments(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object[] arguments) {
            arguments = LaneRabbit.ofTheLane(method, arguments);
        }
    }

    static class OriginalNamesAdvice {
        @Advice.OnMethodEnter
        static void enter(@Advice.Argument(value = 2, readOnly = false) String exchange, @Advice.Argument(value = 3, readOnly = false) String routingKey) {
            exchange = LaneRabbit.originalName(exchange);
            routingKey = LaneRabbit.originalName(routingKey);
        }
    }

    static class OriginalNameAdvice {
        @Advice.OnMethodEnter
        static void enter(@Advice.Argument(value = 0, readOnly = false) String queue) {
            queue = LaneRabbit.originalName(queue);
        }
    }

    static class DeclareAdvice {
        @Advice.OnMethodExit
        static void exit(@Advice.This RabbitAdmin admin) {
            LaneRabbit.declareInTheOtherLanes(admin);
        }
    }

    static class StartConsumersAdvice {
        @Advice.OnMethodEnter
        static void enter(@Advice.This AbstractMessageListenerContainer container) {
            LaneRabbit.startConsumers(container);
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        static void exit() {
            LaneRabbit.consumersStarted();
        }
    }

    static class CreateConsumerAdvice {
        @Advice.OnMethodExit
        static void exit(@Advice.This AbstractMessageListenerContainer container, @Advice.Return Object consumer) {
            LaneRabbit.consumerCreated(container, consumer);
        }
    }

    static class ConsumeAdvice {
        @Advice.OnMethodEnter
        static Lane.Binding enter(@Advice.FieldValue("consumer") Object consumer) {
            return LaneRabbit.consume(consumer);
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        static void exit(@Advice.Enter Lane.Binding binding) {
            if (binding != null) {
                binding.close();
            }
        }
    }

    static class StartDirectAdvice {
        @Advice.OnMethodEnter
        static void enter(@Advice.This AbstractMessageListenerContainer container) {
            LaneRabbit.startDirect(container);
        }
    }

    static class ConsumeDirectAdvice {
        @Advice.OnMethodEnter
        static Lane.Binding enter(@Advice.This AbstractMessageListenerContainer container, @Advice.Argument(1) int index) {
            return LaneRabbit.consumeDirect(container, index);
        }

        @Advice.OnMethodExit(onThrowable = Throwable.class)
        static void exit(@Advice.Enter Lane.Binding binding) {
            if (binding != null) {
                binding.close();
            }
        }
    }
}
