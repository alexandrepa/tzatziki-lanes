package com.decathlon.tzatziki.lanes.spring.kafka;

import org.apache.kafka.clients.consumer.Consumer;

/**
 * Decorates every consumer created when the scenarios run in parallel, by declaring the implementation in
 * {@code META-INF/services/com.decathlon.tzatziki.lanes.spring.kafka.LaneConsumerDecorator}. The decorated consumer is always
 * called from its lane.
 */
public interface LaneConsumerDecorator {

    Consumer<?, ?> decorate(Consumer<?, ?> consumer);
}
