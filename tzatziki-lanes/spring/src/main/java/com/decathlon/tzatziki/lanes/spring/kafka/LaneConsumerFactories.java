package com.decathlon.tzatziki.lanes.spring.kafka;

import com.decathlon.tzatziki.lanes.Lane;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.aopalliance.intercept.MethodInterceptor;
import org.apache.kafka.clients.consumer.Consumer;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.ServiceLoader;

/**
 * Creates the consumers in a lane, in which they are then always called, whatever the thread.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LaneConsumerFactories {

    private static final List<LaneConsumerDecorator> DECORATORS = ServiceLoader
            .load(LaneConsumerDecorator.class, LaneConsumerFactories.class.getClassLoader()).stream()
            .map(ServiceLoader.Provider::get)
            .toList();

    /**
     * The proxy extends the class of the factory, since the application may ask for a {@link DefaultKafkaConsumerFactory}.
     */
    public static ConsumerFactory<?, ?> proxyOf(DefaultKafkaConsumerFactory<?, ?> consumerFactory) {
        if (consumerFactory instanceof LaneConsumerFactory) {
            return consumerFactory;
        }
        LaneConsumers lanes = new LaneConsumers(consumerFactory);
        ProxyFactory proxyFactory = new ProxyFactory(consumerFactory);
        proxyFactory.setProxyTargetClass(!Modifier.isFinal(consumerFactory.getClass().getModifiers()));
        proxyFactory.addInterface(LaneConsumerFactory.class);
        proxyFactory.addAdvice((MethodInterceptor) invocation -> {
            if (!"createConsumer".equals(invocation.getMethod().getName())) {
                return invocation.proceed();
            }
            int lane = lanes.laneOf(invocation.getArguments());
            boolean ofListener = LaneConsumers.isCalledByListenerContainer();
            try (Lane.Binding ignored = Lane.bind(lane)) {
                Consumer<?, ?> consumer = (Consumer<?, ?>) invocation.proceed();
                for (LaneConsumerDecorator decorator : DECORATORS) {
                    consumer = decorator.decorate(consumer);
                }
                return lane == Lane.NONE ? consumer : inLane(lane, ofListener, consumer);
            }
        });
        return (ConsumerFactory<?, ?>) proxyFactory.getProxy(consumerFactory.getClass().getClassLoader());
    }

    private static Object inLane(int lane, boolean ofListener, Consumer<?, ?> consumer) {
        return Proxy.newProxyInstance(LaneSeeks.class.getClassLoader(), new Class[]{Consumer.class, LaneSeeks.LaneConsumer.class},
                (proxy, method, args) -> {
                    if ("tzatzikiLane".equals(method.getName())) {
                        return lane;
                    }
                    if ("poll".equals(method.getName())) {
                        // not restored afterwards, since the same thread is going to execute the listener
                        Lane.bind(lane);
                        if (ofListener) {
                            LaneListeners.consumingInThisThread();
                        }
                        return invoke(consumer, method, args);
                    }
                    try (Lane.Binding ignored = Lane.bind(lane)) {
                        return invoke(consumer, method, args);
                    }
                });
    }

    private static Object invoke(Consumer<?, ?> consumer, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(consumer, args);
        } catch (InvocationTargetException e) {
            throw e.getTargetException();
        }
    }

    /**
     * Marks the factories that are already proxied.
     */
    public interface LaneConsumerFactory {
    }
}
