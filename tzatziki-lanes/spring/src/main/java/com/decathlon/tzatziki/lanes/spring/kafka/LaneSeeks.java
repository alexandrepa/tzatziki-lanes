package com.decathlon.tzatziki.lanes.spring.kafka;

import com.decathlon.tzatziki.lanes.Lane;
import com.decathlon.tzatziki.lanes.spring.LaneInstrumentation;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.implementation.bytecode.assign.Assigner;
import net.bytebuddy.matcher.ElementMatchers;

/**
 * Seeks a listener only in the lane of the scenario asking for it. The callbacks of a listener are those of its consumers in
 * all the lanes: the other ones would seek once done with their current poll, in the middle of another scenario.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LaneSeeks {

    static void install() {
        LaneInstrumentation.install(LaneSeeks.class, agent -> agent
                .type(ElementMatchers.named("org.springframework.kafka.listener.KafkaMessageListenerContainer$ListenerConsumer"))
                .transform((builder, type, classLoader, module, domain) -> builder.visit(Advice.to(SeekAdvice.class)
                        .on(ElementMatchers.nameStartsWith("seek").and(ElementMatchers.isPublic())))));
    }

    public static boolean isOfAnotherLane(Object consumer) {
        return Lane.isBound() && consumer instanceof LaneConsumer laneConsumer && laneConsumer.tzatzikiLane() != Lane.current();
    }

    /**
     * Implemented by the consumers created by {@link LaneConsumerFactories} when the scenarios run in parallel.
     */
    public interface LaneConsumer {
        int tzatzikiLane();
    }

    static class SeekAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        static boolean seek(@Advice.FieldValue(value = "consumer", typing = Assigner.Typing.DYNAMIC) Object consumer) {
            return LaneSeeks.isOfAnotherLane(consumer);
        }
    }
}
