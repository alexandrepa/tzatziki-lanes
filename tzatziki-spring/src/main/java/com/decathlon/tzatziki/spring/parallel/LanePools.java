package com.decathlon.tzatziki.spring.parallel;

import com.decathlon.tzatziki.utils.Lane;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import net.bytebuddy.agent.ByteBuddyAgent;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.matcher.ElementMatchers;

import org.springframework.core.task.SimpleAsyncTaskExecutor;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.UnaryOperator;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

/**
 * Carries the lane to the threads of all the {@link ThreadPoolExecutor}, {@link ScheduledThreadPoolExecutor},
 * {@link ForkJoinPool} and {@link SimpleAsyncTaskExecutor} of the JVM, since the applications and their libraries often create
 * some that are not beans.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class LanePools {

    private static boolean installed = false;

    static synchronized void install() {
        if (installed) {
            return;
        }
        Instrumentation instrumentation = ByteBuddyAgent.install();
        exposeBridge(instrumentation);
        setInBridge("wrapper", (UnaryOperator<Runnable>) task -> Lane.isBound() ? Lane.wrap(task) : task);
        new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(AgentBuilder.RedefinitionStrategy.Listener.ErrorEscalating.FAIL_FAST)
                .ignore(ElementMatchers.none())
                .type(ElementMatchers.is(ThreadPoolExecutor.class))
                .transform((builder, type, classLoader, module, domain) -> builder.visit(Advice.to(ThreadPoolAdvice.class)
                        .on(ElementMatchers.named("execute").and(ElementMatchers.takesArguments(Runnable.class)))))
                .type(ElementMatchers.is(ForkJoinPool.class))
                .transform((builder, type, classLoader, module, domain) -> builder.visit(Advice.to(RunnableAdvice.class)
                        .on(ElementMatchers.named("execute").and(ElementMatchers.takesArguments(Runnable.class)))))
                .type(ElementMatchers.is(ScheduledThreadPoolExecutor.class))
                .transform((builder, type, classLoader, module, domain) -> builder
                        // execute and submit call schedule
                        .visit(Advice.to(RunnableAdvice.class).on(ElementMatchers.nameStartsWith("schedule")
                                .and(ElementMatchers.takesArgument(0, Runnable.class))))
                        .visit(Advice.to(CallableAdvice.class).on(ElementMatchers.named("schedule")
                                .and(ElementMatchers.takesArgument(0, Callable.class)))))
                .type(ElementMatchers.is(SimpleAsyncTaskExecutor.class))
                .transform((builder, type, classLoader, module, domain) -> builder.visit(Advice.to(SimpleAsyncTaskExecutorAdvice.class)
                        .on(ElementMatchers.named("doExecute").and(ElementMatchers.takesArguments(Runnable.class)))))
                .installOn(instrumentation);
        installed = true;
    }

    private static void exposeBridge(Instrumentation instrumentation) {
        String bridge = LanePools.class.getPackageName().replace('.', '/') + "/LanePoolBridge.class";
        try (InputStream bytecode = LanePools.class.getClassLoader().getResourceAsStream(bridge)) {
            Path jar = Files.createTempFile("tzatziki-lanes", ".jar");
            jar.toFile().deleteOnExit();
            try (OutputStream file = Files.newOutputStream(jar); JarOutputStream content = new JarOutputStream(file)) {
                content.putNextEntry(new JarEntry(bridge));
                bytecode.transferTo(content);
                content.closeEntry();
            }
            instrumentation.appendToBootstrapClassLoaderSearch(new JarFile(jar.toFile()));
        } catch (IOException e) {
            throw new UncheckedIOException("couldn't carry the lanes to the thread pools", e);
        }
    }

    /**
     * Cucumber loads all the classes of the glue packages: the bridge may already have been loaded from the classpath, in which
     * case it isn't the one that the classes of the JDK call.
     */
    static void setInBridge(String field, Object value) {
        try {
            Class.forName(LanePoolBridge.class.getName(), true, null).getField(field).set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("couldn't carry the lanes to the classes of the JDK", e);
        }
    }

    static class ThreadPoolAdvice {
        @Advice.OnMethodEnter
        static void execute(@Advice.This ThreadPoolExecutor pool, @Advice.Argument(value = 0, readOnly = false) Runnable task) {
            // the tasks of a priority queue have to remain comparable
            if (!(pool.getQueue() instanceof PriorityBlockingQueue)) {
                task = LanePoolBridge.wrap(task);
            }
        }
    }

    static class RunnableAdvice {
        @Advice.OnMethodEnter
        static void execute(@Advice.Argument(value = 0, readOnly = false) Runnable task) {
            task = LanePoolBridge.wrap(task);
        }
    }

    static class CallableAdvice {
        @Advice.OnMethodEnter
        static void schedule(@Advice.Argument(value = 0, readOnly = false) Callable<?> task) {
            task = LanePoolBridge.wrapCallable(task);
        }
    }

    // this class isn't one of the JDK: the bridge could be the copy of the classpath
    static class SimpleAsyncTaskExecutorAdvice {
        @Advice.OnMethodEnter
        static void execute(@Advice.Argument(value = 0, readOnly = false) Runnable task) {
            task = LaneTasks.carryingLane(task);
        }
    }
}
