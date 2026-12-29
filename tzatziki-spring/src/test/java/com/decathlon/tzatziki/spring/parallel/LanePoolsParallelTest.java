package com.decathlon.tzatziki.spring.parallel;

import com.decathlon.tzatziki.utils.Lane;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.SimpleAsyncTaskExecutor;

import java.io.IOException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LanePoolsParallelTest {

    @Test
    void the_pools_carry_the_lane_even_when_the_bridge_was_already_loaded_from_the_classpath() throws Exception {
        Class.forName(LanePoolBridge.class.getName());
        LanePools.install();

        ExecutorService threadPool = Executors.newCachedThreadPool();
        ExecutorService forkJoinPool = Executors.newWorkStealingPool(1);
        try (Lane.Binding ignored = Lane.bind(2)) {
            assertThat(threadPool.submit(Lane::current).get()).isEqualTo(2);
            assertThat(CompletableFuture.supplyAsync(Lane::current, forkJoinPool).get()).isEqualTo(2);
        } finally {
            threadPool.shutdown();
            forkJoinPool.shutdown();
        }
    }

    @Test
    void the_scheduled_pools_carry_the_lane() throws Exception {
        LanePools.install();

        ScheduledExecutorService pool = Executors.newSingleThreadScheduledExecutor();
        try (Lane.Binding ignored = Lane.bind(2)) {
            BlockingQueue<Integer> lanes = new LinkedBlockingQueue<>();
            pool.execute(() -> lanes.add(Lane.current()));
            pool.schedule(() -> { lanes.add(Lane.current()); }, 1, MILLISECONDS);
            pool.scheduleAtFixedRate(() -> lanes.add(Lane.current()), 1, 1, MILLISECONDS);
            for (int i = 0; i < 5; i++) {
                assertThat(lanes.poll(5, SECONDS)).isEqualTo(2);
            }
            assertThat(pool.submit(Lane::current).get()).isEqualTo(2);
            assertThat(pool.schedule(Lane::current, 1, MILLISECONDS).get()).isEqualTo(2);
            assertThatThrownBy(() -> pool.schedule(() -> { throw new IOException("expected"); }, 1, MILLISECONDS).get())
                    .hasCause(new IOException("expected"));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void the_simple_executors_of_spring_that_are_not_beans_carry_the_lane() throws Exception {
        LanePools.install();

        AsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("not-a-bean-");
        assertThat(executor.submit(Lane::current).get()).isEqualTo(Lane.NONE);
        try (Lane.Binding ignored = Lane.bind(2)) {
            assertThat(executor.submit(Lane::current).get()).isEqualTo(2);
        }
    }
}
