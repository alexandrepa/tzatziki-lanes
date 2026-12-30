package com.decathlon.tzatziki.lanes.spring.kafka;

import com.decathlon.tzatziki.lanes.Lane;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.EmbeddedKafkaKraftBroker;
import org.springframework.util.ClassUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * The broker of each {@link Lane}: the topics, the offsets and the consumer groups keep their names but are isolated.
 * The first lane uses the broker of the application, the other ones an embedded broker started on demand.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LaneBrokers {

    /**
     * The bootstrap servers of the broker of each lane, separated by semicolons.
     */
    public static final String BOOTSTRAP_SERVERS = "tzatziki.parallel.kafka.bootstrap-servers";

    private static final boolean KRAFT = ClassUtils.isPresent("org.springframework.kafka.test.EmbeddedKafkaKraftBroker", LaneBrokers.class.getClassLoader());
    private static final Map<String, List<String>> LANES_BY_ORIGINAL = new HashMap<>();
    private static final Map<String, Consumer<byte[], byte[]>> OFFSET_READERS = new ConcurrentHashMap<>();
    private static Map<String, String> brokerProperties = Map.of();

    public static synchronized void setBrokerProperties(Map<String, String> properties) {
        brokerProperties = Map.copyOf(properties);
    }

    /**
     * @param original the bootstrap servers configured by the application
     * @return the ones to use for the current lane
     */
    public static synchronized String of(String original) {
        if (!Lane.isBound()) {
            return original;
        }
        // an address that has already been routed to a lane doesn't need other brokers
        for (List<String> lanes : LANES_BY_ORIGINAL.values()) {
            if (lanes.contains(original)) {
                return lanes.get(Lane.current() - 1);
            }
        }
        return LANES_BY_ORIGINAL.computeIfAbsent(original, LaneBrokers::start).get(Lane.current() - 1);
    }

    /**
     * @return the bootstrap servers of every broker used so far by the current lane
     */
    private static synchronized Set<String> ofCurrentLane() {
        return LANES_BY_ORIGINAL.values().stream().map(lanes -> lanes.get(Lane.current() - 1)).collect(Collectors.toSet());
    }

    /**
     * The scenario that used the lane before isn't always the same, so what it left in the topics has to be ignored.
     */
    public static Map<TopicPartition, Long> endOffsets() {
        Map<TopicPartition, Long> endOffsets = new HashMap<>();
        ofCurrentLane().forEach(bootstrapServers -> {
            Consumer<byte[], byte[]> consumer = OFFSET_READERS.computeIfAbsent(bootstrapServers, LaneBrokers::offsetReader);
            List<TopicPartition> partitions = consumer.listTopics().values().stream()
                    .flatMap(List::stream)
                    .filter(partition -> !partition.topic().startsWith("__"))
                    .map(partition -> new TopicPartition(partition.topic(), partition.partition()))
                    .toList();
            endOffsets.putAll(consumer.endOffsets(partitions));
        });
        return endOffsets;
    }

    private static Consumer<byte[], byte[]> offsetReader(String bootstrapServers) {
        return new KafkaConsumer<>(Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers),
                new ByteArrayDeserializer(), new ByteArrayDeserializer());
    }

    private static List<String> start(String original) {
        List<String> configured = Lane.configurationOfEachLane(BOOTSTRAP_SERVERS);
        if (!configured.isEmpty()) {
            return configured;
        }
        if (!ClassUtils.isPresent("org.springframework.kafka.test.EmbeddedKafkaBroker", LaneBrokers.class.getClassLoader())) {
            throw new IllegalStateException("each lane needs its own Kafka broker: add org.springframework.kafka:spring-kafka-test to the test classpath to start them, or give their addresses with "
                    + BOOTSTRAP_SERVERS);
        }
        String embeddedBrokers = System.getProperty(EmbeddedKafkaBroker.SPRING_EMBEDDED_KAFKA_BROKERS);
        List<String> lanes = new ArrayList<>();
        lanes.add(original);
        for (int lane = 2; lane <= Lane.count(); lane++) {
            lanes.add(startBroker("tzatziki.parallel.kafka.lane-" + lane));
        }
        // each broker replaces the property when it starts, but the application has to keep using the original one
        if (embeddedBrokers == null) {
            System.clearProperty(EmbeddedKafkaBroker.SPRING_EMBEDDED_KAFKA_BROKERS);
        } else {
            System.setProperty(EmbeddedKafkaBroker.SPRING_EMBEDDED_KAFKA_BROKERS, embeddedBrokers);
        }
        return lanes;
    }

    private static String startBroker(String brokerListProperty) {
        if (KRAFT) {
            EmbeddedKafkaBroker broker = new EmbeddedKafkaKraftBroker(1, 1)
                    .brokerProperties(brokerProperties)
                    .brokerListProperty(brokerListProperty);
            broker.afterPropertiesSet();
            return broker.getBrokersAsString();
        }
        // Spring Kafka 3.0, of Spring Boot 3.0 and 3.1, only has this one. It was a class, and it is now an interface
        try {
            Class<?> type = EmbeddedKafkaBroker.class;
            Object broker = type.getConstructor(int.class, boolean.class, int.class, String[].class).newInstance(1, true, 1, new String[0]);
            type.getMethod("brokerProperties", Map.class).invoke(broker, brokerProperties);
            type.getMethod("brokerListProperty", String.class).invoke(broker, brokerListProperty);
            type.getMethod("afterPropertiesSet").invoke(broker);
            return (String) type.getMethod("getBrokersAsString").invoke(broker);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("couldn't start the Kafka broker of a lane", e);
        }
    }

    static String bootstrapServersOf(Map<String, Object> properties) {
        Object bootstrapServers = properties.get("bootstrap.servers");
        return bootstrapServers instanceof Iterable<?> servers
                ? StreamSupport.stream(servers.spliterator(), false).map(String::valueOf).collect(Collectors.joining(","))
                : String.valueOf(bootstrapServers);
    }

    static IllegalStateException noScenario(String action) {
        return new IllegalStateException("%s from the thread '%s' which belongs to no scenario: it can't be routed to the right broker. Propagate the lane with Lane.wrap(...) or run this scenario alone with @isolated"
                .formatted(action, Thread.currentThread().getName()));
    }
}
