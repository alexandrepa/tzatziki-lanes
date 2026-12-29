package com.decathlon.tzatziki.spring.parallel;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;

/**
 * Called by the thread pools and the http clients of the JDK, hence loaded by the bootstrap class loader: it can't depend on anything else than the JDK.
 * A copy of it might also be loaded from the classpath, that nothing calls: see {@link LanePools}.
 */
public final class LanePoolBridge {

    public static volatile UnaryOperator<Runnable> wrapper;
    /**
     * Gives the lane to send to a host and port, null if they aren't the ones of the application.
     */
    public static volatile BiFunction<String, Integer, String> laneOfRequests;

    private LanePoolBridge() {
    }

    public static Runnable wrap(Runnable task) {
        UnaryOperator<Runnable> current = wrapper;
        return current == null || task == null ? task : current.apply(task);
    }

    public static String laneOfRequestTo(String host, int port) {
        BiFunction<String, Integer, String> current = laneOfRequests;
        return current == null ? null : current.apply(host, port);
    }

    public static <T> Callable<T> wrapCallable(Callable<T> task) {
        if (task == null) {
            return null;
        }
        FutureTask<T> call = new FutureTask<>(task);
        Runnable wrapped = wrap(call);
        return wrapped == call ? task : () -> {
            wrapped.run();
            try {
                return call.get();
            } catch (ExecutionException e) {
                if (e.getCause() instanceof Exception exception) {
                    throw exception;
                }
                throw (Error) e.getCause();
            }
        };
    }
}
