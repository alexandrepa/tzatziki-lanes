package com.decathlon.tzatziki.lanes.spring.kafka;

import com.decathlon.tzatziki.lanes.Lane;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import net.bytebuddy.agent.ByteBuddyAgent;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.method.MethodDescription;
import net.bytebuddy.implementation.bytecode.assign.Assigner;
import net.bytebuddy.matcher.ElementMatcher;
import net.bytebuddy.matcher.ElementMatchers;
import org.springframework.kafka.listener.AbstractMessageListenerContainer;
import org.springframework.kafka.listener.ConcurrentMessageListenerContainer;
import org.springframework.kafka.listener.KafkaMessageListenerContainer;
import org.springframework.kafka.listener.MessageListenerContainer;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static net.bytebuddy.matcher.ElementMatchers.isAbstract;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.not;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesNoArguments;

/**
 * Starts, stops, pauses and resumes a listener only in the lane of the scenario asking for it: the consumers of a listener are
 * spread over the lanes by {@link LaneConsumers}, and each of them has its own container.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LaneListeners {

    private static final String LISTENER_PACKAGE = "org.springframework.kafka.listener.";
    /**
     * the lane for which the current thread is starting a listener that wasn't running in any of them
     */
    private static final ThreadLocal<Integer> STARTING = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> CONSUMING = new ThreadLocal<>();

    private static boolean installed = false;

    static synchronized void install() {
        if (installed) {
            return;
        }
        new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(AgentBuilder.RedefinitionStrategy.Listener.ErrorEscalating.FAIL_FAST)
                .type(ElementMatchers.namedOneOf(LISTENER_PACKAGE + "AbstractMessageListenerContainer", LISTENER_PACKAGE + "ConcurrentMessageListenerContainer"))
                .transform((builder, type, classLoader, module, domain) -> builder
                        .visit(Advice.to(StartAdvice.class).on(concrete("start").and(takesNoArguments())))
                        .visit(Advice.to(StopAdvice.class).on(concrete("stop").and(takesArgument(0, boolean.class))))
                        .visit(Advice.to(StopWithCallbackAdvice.class).on(concrete("stop").and(takesArgument(0, Runnable.class))))
                        .visit(Advice.to(PauseAdvice.class).on(concrete("pause")))
                        .visit(Advice.to(ResumeAdvice.class).on(concrete("resume")))
                        .visit(Advice.to(IsRunningAdvice.class).on(concrete("isRunning")))
                        .visit(Advice.to(IsPauseRequestedAdvice.class).on(concrete("isPauseRequested")))
                        .visit(Advice.to(IsPausedAdvice.class).on(concrete("isContainerPaused"))))
                .installOn(ByteBuddyAgent.install());
        installed = true;
    }

    private static ElementMatcher.Junction<MethodDescription> concrete(String name) {
        return named(name).and(isPublic()).and(not(isAbstract()));
    }

    /**
     * The threads of the consumers belong to a lane, but Spring Kafka has to know the real state of the container from them.
     */
    static void consumingInThisThread() {
        CONSUMING.set(true);
    }

    /**
     * @return whether the call has been handled
     */
    public static boolean start(Object container) {
        Integer starting = STARTING.get();
        if (starting != null) {
            return container instanceof KafkaMessageListenerContainer<?, ?> child && laneOf(child) != starting;
        }
        if (!isSplit(container)) {
            return false;
        }
        ConcurrentMessageListenerContainer<?, ?> listener = (ConcurrentMessageListenerContainer<?, ?>) container;
        int lane = Lane.current();
        synchronized (listener) {
            STARTING.set(lane);
            try {
                if (listener.isRunning()) {
                    ofLane(listener).stream().filter(child -> !child.isRunning()).forEach(MessageListenerContainer::start);
                } else {
                    listener.start();
                }
            } finally {
                STARTING.remove();
            }
        }
        return true;
    }

    /**
     * @return whether the call has been handled
     */
    public static boolean stop(Object container, boolean wait) {
        if (!isSplit(container)) {
            return false;
        }
        ConcurrentMessageListenerContainer<?, ?> listener = (ConcurrentMessageListenerContainer<?, ?>) container;
        CountDownLatch stopped = new CountDownLatch(1);
        stop(listener, stopped::countDown);
        if (wait) {
            try {
                stopped.await(listener.getContainerProperties().getShutdownTimeout(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return true;
    }

    /**
     * @return whether the call has been handled
     */
    public static boolean stop(Object container, Runnable callback) {
        if (!isSplit(container)) {
            return false;
        }
        List<? extends MessageListenerContainer> running = ofLane(container).stream().filter(MessageListenerContainer::isRunning).toList();
        if (running.isEmpty()) {
            callback.run();
        }
        AtomicInteger remaining = new AtomicInteger(running.size());
        running.forEach(child -> child.stop(() -> {
            if (remaining.decrementAndGet() == 0) {
                callback.run();
            }
        }));
        return true;
    }

    /**
     * @return whether the call has been handled
     */
    public static boolean pause(Object container) {
        return forEachOfLane(container, MessageListenerContainer::pause);
    }

    /**
     * @return whether the call has been handled
     */
    public static boolean resume(Object container) {
        return forEachOfLane(container, MessageListenerContainer::resume);
    }

    private static boolean forEachOfLane(Object container, Consumer<MessageListenerContainer> action) {
        if (!isSplit(container)) {
            return false;
        }
        ofLane(container).forEach(action);
        return true;
    }

    public static boolean isRunning(Object container, boolean running) {
        return running && !Boolean.TRUE.equals(CONSUMING.get()) && isSplit(container)
                ? ofLane(container).stream().anyMatch(MessageListenerContainer::isRunning)
                : running;
    }

    public static boolean isPauseRequested(Object container, boolean requested) {
        return !requested && isSplit(container)
                ? ofLane(container).stream().anyMatch(MessageListenerContainer::isPauseRequested)
                : requested;
    }

    public static boolean isPaused(Object container, boolean paused) {
        if (paused || !isSplit(container)) {
            return paused;
        }
        List<? extends MessageListenerContainer> children = ofLane(container);
        return !children.isEmpty() && children.stream().allMatch(MessageListenerContainer::isContainerPaused);
    }

    /**
     * Without a lane, the application itself is starting or closing.
     */
    private static boolean isSplit(Object container) {
        return container instanceof ConcurrentMessageListenerContainer<?, ?> && Lane.isParallel() && Lane.isBound() && STARTING.get() == null;
    }

    private static List<? extends AbstractMessageListenerContainer<?, ?>> ofLane(Object container) {
        return ((ConcurrentMessageListenerContainer<?, ?>) container).getContainers().stream()
                .filter(child -> laneOf(child) == Lane.current())
                .toList();
    }

    /**
     * The name of a child is the one of the listener followed by its index.
     */
    private static int laneOf(AbstractMessageListenerContainer<?, ?> child) {
        String name = child.getBeanName();
        return LaneConsumers.laneOfChildContainer(Integer.parseInt(name.substring(name.lastIndexOf('-') + 1)));
    }

    static class StartAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        static boolean start(@Advice.This(typing = Assigner.Typing.DYNAMIC) Object container) {
            return LaneListeners.start(container);
        }
    }

    static class StopAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        static boolean stop(@Advice.This(typing = Assigner.Typing.DYNAMIC) Object container, @Advice.Argument(0) boolean wait) {
            return LaneListeners.stop(container, wait);
        }
    }

    static class StopWithCallbackAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        static boolean stop(@Advice.This(typing = Assigner.Typing.DYNAMIC) Object container, @Advice.Argument(0) Runnable callback) {
            return LaneListeners.stop(container, callback);
        }
    }

    static class PauseAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        static boolean pause(@Advice.This(typing = Assigner.Typing.DYNAMIC) Object container) {
            return LaneListeners.pause(container);
        }
    }

    static class ResumeAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        static boolean resume(@Advice.This(typing = Assigner.Typing.DYNAMIC) Object container) {
            return LaneListeners.resume(container);
        }
    }

    static class IsRunningAdvice {
        @Advice.OnMethodExit
        static void isRunning(@Advice.This(typing = Assigner.Typing.DYNAMIC) Object container, @Advice.Return(readOnly = false) boolean running) {
            running = LaneListeners.isRunning(container, running);
        }
    }

    static class IsPauseRequestedAdvice {
        @Advice.OnMethodExit
        static void isPauseRequested(@Advice.This(typing = Assigner.Typing.DYNAMIC) Object container, @Advice.Return(readOnly = false) boolean requested) {
            requested = LaneListeners.isPauseRequested(container, requested);
        }
    }

    static class IsPausedAdvice {
        @Advice.OnMethodExit
        static void isContainerPaused(@Advice.This(typing = Assigner.Typing.DYNAMIC) Object container, @Advice.Return(readOnly = false) boolean paused) {
            paused = LaneListeners.isPaused(container, paused);
        }
    }
}
