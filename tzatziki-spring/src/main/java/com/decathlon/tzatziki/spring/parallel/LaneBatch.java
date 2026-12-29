package com.decathlon.tzatziki.spring.parallel;

import com.decathlon.tzatziki.utils.LaneLocal;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.batch.core.scope.context.JobSynchronizationManager;
import org.springframework.batch.core.scope.context.StepSynchronizationManager;
import org.springframework.batch.core.scope.context.SynchronizationManagerSupport;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.AbstractMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Spring Batch holds the contexts of the running jobs and steps, and so their @StepScope and @JobScope beans, in static maps
 * whose keys are compared by id. Each lane has its own database, hence executions with the same ids as the other ones.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class LaneBatch {

    private static boolean installed = false;

    static synchronized void install() {
        if (installed) {
            return;
        }
        for (Class<?> type : new Class<?>[]{JobSynchronizationManager.class, StepSynchronizationManager.class}) {
            Object manager = ReflectionTestUtils.getField(type, "manager");
            for (String field : new String[]{"contexts", "counts"}) {
                ReflectionTestUtils.setField(manager, SynchronizationManagerSupport.class, field, new LaneMap<>(), Map.class);
            }
        }
        installed = true;
    }

    private static class LaneMap<K, V> extends AbstractMap<K, V> {

        private final LaneLocal<Map<K, V>> maps = new LaneLocal<>(ConcurrentHashMap::new);

        @Override
        public V get(Object key) {
            return maps.get().get(key);
        }

        @Override
        public boolean containsKey(Object key) {
            return maps.get().containsKey(key);
        }

        @Override
        public V put(K key, V value) {
            return maps.get().put(key, value);
        }

        @Override
        public V computeIfAbsent(K key, Function<? super K, ? extends V> value) {
            return maps.get().computeIfAbsent(key, value);
        }

        @Override
        public V remove(Object key) {
            return maps.get().remove(key);
        }

        @Override
        public Set<Entry<K, V>> entrySet() {
            return maps.get().entrySet();
        }
    }
}
